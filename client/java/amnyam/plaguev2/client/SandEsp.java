package amnyam.plaguev2.client;

import amnyam.plaguev2.module.Module;
import amnyam.plaguev2.module.ModuleManager;
import amnyam.plaguev2.module.impl.AutoSandModule;
import amnyam.plaguev2.module.impl.SandEspModule;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.function.Predicate;

/**
 * Sand ESP: debug overlay for AutoSand.
 *
 * Registers its own module and its own events, so it only needs a
 * second client entrypoint in fabric.mod.json.
 *
 * Colors:
 *   green  - sand AutoSand notices (has a free side)
 *   yellow - covered sand, AutoSand notices it (Dig Obstacles is on)
 *   gray   - covered sand, AutoSand ignores it
 *   red    - sand AutoSand gave up on (temporary blacklist)
 *   blue   - sand outside AutoSand's Search Radius
 *   white  - current AutoSand target
 *   pink   - free air cell AutoSand is flying to
 *
 * The rendering code follows the Fabric documentation for 1.21.11
 * ("Rendering in the World").
 */
public final class SandEsp implements ClientModInitializer {

    private enum Kind {
        OK(0.20f, 0.90f, 0.40f),
        COVERED_ALLOWED(0.98f, 0.82f, 0.20f),
        COVERED_IGNORED(0.60f, 0.60f, 0.65f),
        BLACKLISTED(0.95f, 0.25f, 0.25f),
        TOO_FAR(0.30f, 0.55f, 1.00f);

        private final float red;
        private final float green;
        private final float blue;

        Kind(float red, float green, float blue) {
            this.red = red;
            this.green = green;
            this.blue = blue;
        }
    }

    private record EspBox(
            int x,
            int y,
            int z,
            float red,
            float green,
            float blue
    ) {
    }

    private static final Predicate<BlockState> IS_SAND =
            state -> state.is(BlockTags.SAND);

    private static final RenderPipeline FILLED_THROUGH_WALLS =
            RenderPipelines.register(
                    RenderPipeline.builder(
                                    RenderPipelines.DEBUG_FILLED_SNIPPET
                            )
                            .withLocation(
                                    Identifier.fromNamespaceAndPath(
                                            "plaguev2",
                                            "pipeline/sand_esp_filled"
                                    )
                            )
                            .withDepthTestFunction(
                                    DepthTestFunction.NO_DEPTH_TEST
                            )
                            .build()
            );

    private static final ByteBufferBuilder ALLOCATOR =
            new ByteBufferBuilder(RenderType.SMALL_BUFFER_SIZE);

    private static final Vector4f COLOR_MODULATOR =
            new Vector4f(1f, 1f, 1f, 1f);

    private static final Vector3f MODEL_OFFSET = new Vector3f();
    private static final Matrix4f TEXTURE_MATRIX = new Matrix4f();

    private static final int REFRESH_TICKS = 10;

    private static MappableRingBuffer vertexBuffer;

    private static volatile List<EspBox> boxes = List.of();
    private static int refreshTimer;

    @Override
    public void onInitializeClient() {
        // Registered before Plaguev2Client runs, so the saved config
        // is applied to this module as well.
        ModuleManager.getInstance().register(new SandEspModule());

        ClientTickEvents.END_CLIENT_TICK.register(SandEsp::tick);
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(SandEsp::render);

        ClientLifecycleEvents.CLIENT_STOPPING.register(
                client -> close()
        );
    }

    // ------------------------------------------------------------
    // Scanning (client tick)
    // ------------------------------------------------------------

    private static SandEspModule module() {
        Module found = ModuleManager.getInstance()
                .getModule("Sand ESP");

        if (found instanceof SandEspModule esp && esp.isEnabled()) {
            return esp;
        }

        return null;
    }

    private static void tick(Minecraft client) {
        SandEspModule esp = module();

        if (esp == null
                || client.player == null
                || client.level == null) {

            if (!boxes.isEmpty()) {
                boxes = List.of();
            }

            refreshTimer = 0;
            return;
        }

        if (refreshTimer-- > 0) {
            return;
        }

        refreshTimer = REFRESH_TICKS;
        boxes = scan(client, esp);
    }

    private record SectionRef(
            LevelChunkSection section,
            int baseX,
            int baseY,
            int baseZ,
            double minDistance
    ) {
    }

    private static List<EspBox> scan(
            Minecraft client,
            SandEspModule esp
    ) {
        ClientLevel level = client.level;

        int radius = esp.radius.getValue().intValue();
        int maxBlocks = esp.maxBlocks.getValue().intValue();

        boolean showCovered = esp.showCovered.isEnabled();
        boolean showIgnored = esp.showIgnored.isEnabled();

        // Same rules as AutoSand, so the colors match its decisions.
        double sandRadius = 96.0;
        boolean dig = false;

        Module sandModule = ModuleManager.getInstance()
                .getModule("AutoSand");

        if (sandModule instanceof AutoSandModule sand) {
            sandRadius = sand.searchRadius.getValue();
            dig = sand.digObstacles.isEnabled();
        }

        Vec3 eye = client.player.getEyePosition();
        BlockPos origin = client.player.blockPosition();

        int minChunkX = (origin.getX() - radius) >> 4;
        int maxChunkX = (origin.getX() + radius) >> 4;
        int minChunkZ = (origin.getZ() - radius) >> 4;
        int maxChunkZ = (origin.getZ() + radius) >> 4;

        int minSection = level.getMinSectionY();

        List<SectionRef> refs = new ArrayList<>();

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }

                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();

                for (int index = 0; index < sections.length; index++) {
                    LevelChunkSection section = sections[index];

                    if (section.hasOnlyAir()
                            || !section.maybeHas(IS_SAND)) {
                        continue;
                    }

                    int baseX = cx << 4;
                    int baseY = (minSection + index) << 4;
                    int baseZ = cz << 4;

                    double distance =
                            boxDistance(eye, baseX, baseY, baseZ);

                    if (distance > radius) {
                        continue;
                    }

                    refs.add(
                            new SectionRef(
                                    section,
                                    baseX,
                                    baseY,
                                    baseZ,
                                    distance
                            )
                    );
                }
            }
        }

        refs.sort(Comparator.comparingDouble(SectionRef::minDistance));

        List<EspBox> result = new ArrayList<>();

        BlockPos.MutableBlockPos pos =
                new BlockPos.MutableBlockPos();

        BlockPos.MutableBlockPos neighbor =
                new BlockPos.MutableBlockPos();

        for (SectionRef ref : refs) {
            if (result.size() >= maxBlocks) {
                break;
            }

            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int ly = 0; ly < 16; ly++) {
                        if (!ref.section().getBlockState(lx, ly, lz)
                                .is(BlockTags.SAND)) {
                            continue;
                        }

                        pos.set(
                                ref.baseX() + lx,
                                ref.baseY() + ly,
                                ref.baseZ() + lz
                        );

                        double distance = distanceTo(eye, pos);

                        if (distance > radius) {
                            continue;
                        }

                        // 0 = interior, 1 = exposed, 2 = covered.
                        int exposure = exposure(level, pos, neighbor);

                        if (exposure == 0) {
                            continue;
                        }

                        Kind kind;

                        if (AutoSand.isBlacklisted(pos)) {
                            kind = Kind.BLACKLISTED;

                        } else if (distance > sandRadius) {
                            kind = Kind.TOO_FAR;

                        } else if (exposure == 1) {
                            kind = Kind.OK;

                        } else {
                            kind = dig
                                    ? Kind.COVERED_ALLOWED
                                    : Kind.COVERED_IGNORED;
                        }

                        boolean covered =
                                kind == Kind.COVERED_ALLOWED
                                        || kind == Kind.COVERED_IGNORED;

                        boolean ignored =
                                kind == Kind.COVERED_IGNORED
                                        || kind == Kind.BLACKLISTED
                                        || kind == Kind.TOO_FAR;

                        if (covered && !showCovered) {
                            continue;
                        }

                        if (ignored && !showIgnored) {
                            continue;
                        }

                        result.add(
                                new EspBox(
                                        pos.getX(),
                                        pos.getY(),
                                        pos.getZ(),
                                        kind.red,
                                        kind.green,
                                        kind.blue
                                )
                        );
                    }
                }
            }
        }

        return result;
    }

    /**
     * 0 = sand surrounded only by sand (not interesting),
     * 1 = at least one side touches air,
     * 2 = no air, but covered by some other block.
     */
    private static int exposure(
            ClientLevel level,
            BlockPos pos,
            BlockPos.MutableBlockPos neighbor
    ) {
        boolean covered = false;

        for (Direction direction : Direction.values()) {
            neighbor.setWithOffset(pos, direction);

            BlockState state = level.getBlockState(neighbor);

            if (state.isAir()) {
                return 1;
            }

            if (!state.is(BlockTags.SAND)) {
                covered = true;
            }
        }

        return covered ? 2 : 0;
    }

    private static double boxDistance(
            Vec3 point,
            int x,
            int y,
            int z
    ) {
        double dx = Math.max(
                Math.max(x - point.x, 0.0),
                point.x - (x + 16)
        );

        double dy = Math.max(
                Math.max(y - point.y, 0.0),
                point.y - (y + 16)
        );

        double dz = Math.max(
                Math.max(z - point.z, 0.0),
                point.z - (z + 16)
        );

        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double distanceTo(Vec3 eye, BlockPos pos) {
        double dx = pos.getX() + 0.5 - eye.x;
        double dy = pos.getY() + 0.5 - eye.y;
        double dz = pos.getZ() + 0.5 - eye.z;

        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // ------------------------------------------------------------
    // Rendering (world render event)
    // ------------------------------------------------------------

    private static void render(WorldRenderContext context) {
        SandEspModule esp = module();
        List<EspBox> list = esp == null ? List.of() : boxes;

        boolean v2Active = AutoSandV2.isActive();
        BlockPos target = v2Active ? AutoSandV2.getTarget() : AutoSand.getTarget();
        BlockPos cell = v2Active ? AutoSandV2.getNextWaypoint() : AutoSand.getApproachCell();

        if (list.isEmpty() && target == null && cell == null) {
            return;
        }

        float alpha = esp == null
                ? 0.0f
                : esp.opacity.getValue().floatValue();

        PoseStack matrices = context.matrices();
        Vec3 camera = context.worldState().cameraRenderState.pos;

        matrices.pushPose();
        matrices.translate(-camera.x, -camera.y, -camera.z);

        BufferBuilder buffer = new BufferBuilder(
                ALLOCATOR,
                FILLED_THROUGH_WALLS.getVertexFormatMode(),
                FILLED_THROUGH_WALLS.getVertexFormat()
        );

        Matrix4fc pose = matrices.last().pose();

        for (EspBox box : list) {
            filledBox(
                    pose,
                    buffer,
                    box.x(),
                    box.y(),
                    box.z(),
                    box.x() + 1.0f,
                    box.y() + 1.0f,
                    box.z() + 1.0f,
                    box.red(),
                    box.green(),
                    box.blue(),
                    alpha
            );
        }

        if (target != null) {
            float e = 0.03f;

            filledBox(
                    pose,
                    buffer,
                    target.getX() - e,
                    target.getY() - e,
                    target.getZ() - e,
                    target.getX() + 1.0f + e,
                    target.getY() + 1.0f + e,
                    target.getZ() + 1.0f + e,
                    1.0f,
                    1.0f,
                    1.0f,
                    0.60f
            );
        }

        if (cell != null) {
            filledBox(
                    pose,
                    buffer,
                    cell.getX() + 0.35f,
                    cell.getY() + 0.35f,
                    cell.getZ() + 0.35f,
                    cell.getX() + 0.65f,
                    cell.getY() + 0.65f,
                    cell.getZ() + 0.65f,
                    1.0f,
                    0.25f,
                    0.85f,
                    0.85f
            );
        }

        if (target != null && Minecraft.getInstance().player != null) {
            Vec3 from = Minecraft.getInstance().player.getEyePosition();
            Vec3 destination = v2Active
                    ? AutoSandV2.getNavigationPoint() : AutoSand.getNavigationPoint();
            if (destination != null) {
                drawArrow(pose, buffer, from, destination);
            }
        }

        matrices.popPose();

        draw(Minecraft.getInstance(), FILLED_THROUGH_WALLS, buffer);
    }

    /** Draw a small through-wall breadcrumb arrow to AutoSand's target. */
    private static void drawArrow(
            Matrix4fc pose,
            BufferBuilder buffer,
            Vec3 from,
            Vec3 to
    ) {
        double dx = to.x - from.x;
        double dy = to.y - from.y;
        double dz = to.z - from.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 0.1) {
            return;
        }

        int steps = Math.max(2, Math.min(64, (int) (length / 0.35)));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            double x = from.x + dx * t;
            double y = from.y + dy * t;
            double z = from.z + dz * t;
            float radius = i == steps ? 0.045f : 0.009f;
            filledBox(
                    pose, buffer,
                    (float) x - radius, (float) y - radius, (float) z - radius,
                    (float) x + radius, (float) y + radius, (float) z + radius,
                    0.10f, 0.95f, 1.0f, 0.75f
            );
        }

        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal < 0.001) {
            return;
        }

        double ux = dx / horizontal;
        double uz = dz / horizontal;
        double backX = to.x - ux * 0.55;
        double backZ = to.z - uz * 0.55;
        double sideX = -uz * 0.28;
        double sideZ = ux * 0.28;
        drawArrowWing(pose, buffer, to, backX + sideX, backZ + sideZ);
        drawArrowWing(pose, buffer, to, backX - sideX, backZ - sideZ);
    }

    private static void drawArrowWing(
            Matrix4fc pose,
            BufferBuilder buffer,
            Vec3 tip,
            double endX,
            double endZ
    ) {
        double dx = endX - tip.x;
        double dy = tip.y - 0.1 - tip.y;
        double dz = endZ - tip.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int steps = Math.max(2, (int) (length / 0.10));
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            float x = (float) (tip.x + dx * t);
            float y = (float) (tip.y + dy * t);
            float z = (float) (tip.z + dz * t);
            filledBox(
                    pose, buffer,
                    x - 0.018f, y - 0.018f, z - 0.018f,
                    x + 0.018f, y + 0.018f, z + 0.018f,
                    0.10f, 0.95f, 1.0f, 0.95f
            );
        }
    }

    private static void filledBox(
            Matrix4fc positionMatrix,
            BufferBuilder buffer,
            float minX,
            float minY,
            float minZ,
            float maxX,
            float maxY,
            float maxZ,
            float red,
            float green,
            float blue,
            float alpha
    ) {
        // Front face
        buffer.addVertex(positionMatrix, minX, minY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, minY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, maxY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, maxY, maxZ).setColor(red, green, blue, alpha);

        // Back face
        buffer.addVertex(positionMatrix, maxX, minY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, minY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, maxY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, maxY, minZ).setColor(red, green, blue, alpha);

        // Left face
        buffer.addVertex(positionMatrix, minX, minY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, minY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, maxY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, maxY, minZ).setColor(red, green, blue, alpha);

        // Right face
        buffer.addVertex(positionMatrix, maxX, minY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, minY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, maxY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, maxY, maxZ).setColor(red, green, blue, alpha);

        // Top face
        buffer.addVertex(positionMatrix, minX, maxY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, maxY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, maxY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, maxY, minZ).setColor(red, green, blue, alpha);

        // Bottom face
        buffer.addVertex(positionMatrix, minX, minY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, minY, minZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, maxX, minY, maxZ).setColor(red, green, blue, alpha);
        buffer.addVertex(positionMatrix, minX, minY, maxZ).setColor(red, green, blue, alpha);
    }

    // ------------------------------------------------------------
    // Drawing phase (from the Fabric docs, 1.21.11)
    // ------------------------------------------------------------

    private static void draw(
            Minecraft client,
            RenderPipeline pipeline,
            BufferBuilder buffer
    ) {
        MeshData builtBuffer = buffer.buildOrThrow();
        MeshData.DrawState drawParameters = builtBuffer.drawState();
        VertexFormat format = drawParameters.format();

        GpuBuffer vertices = upload(drawParameters, format, builtBuffer);

        drawMesh(
                client,
                pipeline,
                builtBuffer,
                drawParameters,
                vertices,
                format
        );

        // Rotate the vertex buffer so we are less likely to use
        // buffers that the GPU is still using.
        vertexBuffer.rotate();
    }

    private static GpuBuffer upload(
            MeshData.DrawState drawParameters,
            VertexFormat format,
            MeshData builtBuffer
    ) {
        int vertexBufferSize =
                drawParameters.vertexCount() * format.getVertexSize();

        if (vertexBuffer == null
                || vertexBuffer.size() < vertexBufferSize) {

            if (vertexBuffer != null) {
                vertexBuffer.close();
            }

            vertexBuffer = new MappableRingBuffer(
                    () -> "plaguev2 sand esp",
                    GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_MAP_WRITE,
                    vertexBufferSize
            );
        }

        CommandEncoder commandEncoder =
                RenderSystem.getDevice().createCommandEncoder();

        try (GpuBuffer.MappedView mappedView =
                     commandEncoder.mapBuffer(
                             vertexBuffer.currentBuffer().slice(
                                     0,
                                     builtBuffer.vertexBuffer().remaining()
                             ),
                             false,
                             true
                     )) {

            MemoryUtil.memCopy(
                    builtBuffer.vertexBuffer(),
                    mappedView.data()
            );
        }

        return vertexBuffer.currentBuffer();
    }

    private static void drawMesh(
            Minecraft client,
            RenderPipeline pipeline,
            MeshData builtBuffer,
            MeshData.DrawState drawParameters,
            GpuBuffer vertices,
            VertexFormat format
    ) {
        GpuBuffer indices;
        VertexFormat.IndexType indexType;

        if (pipeline.getVertexFormatMode() == VertexFormat.Mode.QUADS) {
            // Sort the quads if there is translucency.
            builtBuffer.sortQuads(
                    ALLOCATOR,
                    RenderSystem.getProjectionType().vertexSorting()
            );

            indices = pipeline.getVertexFormat()
                    .uploadImmediateIndexBuffer(
                            builtBuffer.indexBuffer()
                    );

            indexType = builtBuffer.drawState().indexType();

        } else {
            RenderSystem.AutoStorageIndexBuffer shapeIndexBuffer =
                    RenderSystem.getSequentialBuffer(
                            pipeline.getVertexFormatMode()
                    );

            indices = shapeIndexBuffer.getBuffer(
                    drawParameters.indexCount()
            );

            indexType = shapeIndexBuffer.type();
        }

        GpuBufferSlice dynamicTransforms =
                RenderSystem.getDynamicUniforms().writeTransform(
                        RenderSystem.getModelViewMatrix(),
                        COLOR_MODULATOR,
                        MODEL_OFFSET,
                        TEXTURE_MATRIX
                );

        try (RenderPass renderPass = RenderSystem.getDevice()
                .createCommandEncoder()
                .createRenderPass(
                        () -> "plaguev2 sand esp rendering",
                        client.getMainRenderTarget()
                                .getColorTextureView(),
                        OptionalInt.empty(),
                        client.getMainRenderTarget()
                                .getDepthTextureView(),
                        OptionalDouble.empty()
                )) {

            renderPass.setPipeline(pipeline);

            RenderSystem.bindDefaultUniforms(renderPass);
            renderPass.setUniform("DynamicTransforms", dynamicTransforms);

            renderPass.setVertexBuffer(0, vertices);
            renderPass.setIndexBuffer(indices, indexType);

            renderPass.drawIndexed(
                    0 / format.getVertexSize(),
                    0,
                    drawParameters.indexCount(),
                    1
            );
        }

        builtBuffer.close();
    }

    // ------------------------------------------------------------
    // Cleanup
    // ------------------------------------------------------------

    private static void close() {
        ALLOCATOR.close();

        if (vertexBuffer != null) {
            vertexBuffer.close();
            vertexBuffer = null;
        }
    }
}
