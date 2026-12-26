package amnyam.plaguev2.client;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import fun.crashsystem.jdrpc.DiscordIPC;
import fun.crashsystem.jdrpc.DiscordIPCConfig;
import fun.crashsystem.jdrpc.activity.Activity;
import fun.crashsystem.jdrpc.activity.ActivityType;
import fun.crashsystem.jdrpc.command.CommandExecutor;
import fun.crashsystem.jdrpc.connection.Connection;
import fun.crashsystem.jdrpc.connection.ConnectionManager;
import fun.crashsystem.jdrpc.util.ProcessId;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;

import java.lang.reflect.Field;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DiscordRpc {

    private static final long APPLICATION_ID =
            1583320888139452418L;

    private static final String CLIENT_NAME =
            "Build : Test 1.21.11";

    private static final String ROLE = "Developer";
    private static final String UID = "1";

    private static final String LARGE_IMAGE = "plague_logo";
    private static final String SMALL_IMAGE = "developer";

    private static final long RETRY_DELAY = 10_000L;

    private static final AtomicBoolean REGISTERED =
            new AtomicBoolean(false);

    private static final AtomicBoolean START_QUEUED =
            new AtomicBoolean(false);

    private static final AtomicBoolean STOP_QUEUED =
            new AtomicBoolean(false);

    private static final ExecutorService RPC_EXECUTOR =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(
                        runnable,
                        "Plague-Discord-RPC"
                );

                thread.setDaemon(true);
                return thread;
            });

    private static volatile boolean desiredEnabled;
    private static volatile boolean running;

    private static volatile long nextRetryAt;

    private static volatile DiscordIPC discord;

    private static final long START_TIME =
            System.currentTimeMillis() / 1000L;

    private DiscordRpc() {
    }

    // ------------------------------------------------------------
    // Registration
    // ------------------------------------------------------------

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }

        ClientLifecycleEvents.CLIENT_STOPPING.register(
                client -> stop()
        );
    }

    // ------------------------------------------------------------
    // Module synchronization
    // ------------------------------------------------------------

    public static void sync(boolean enabled) {
        boolean previous = desiredEnabled;

        if (previous != enabled) {
            desiredEnabled = enabled;

            if (enabled) {
                nextRetryAt = 0L;

                System.out.println(
                        "[plague] Discord RPC enabled."
                );

            } else {
                System.out.println(
                        "[plague] Discord RPC disabled."
                );
            }
        }

        if (enabled) {
            DiscordIPC current = discord;

            if (current != null && current.isConnected()) {
                return;
            }

            if (System.currentTimeMillis() < nextRetryAt) {
                return;
            }

            queueStart();
            return;
        }

        if (!previous
                && discord == null
                && !START_QUEUED.get()) {
            return;
        }

        queueStop();
    }

    public static void start() {
        sync(true);
    }

    public static void stop() {
        sync(false);
    }

    public static boolean isRunning() {
        return running;
    }

    // ------------------------------------------------------------
    // Executor queue
    // ------------------------------------------------------------

    private static void queueStart() {
        if (!START_QUEUED.compareAndSet(false, true)) {
            return;
        }

        try {
            RPC_EXECUTOR.execute(() -> {
                try {
                    startWorker();
                } finally {
                    START_QUEUED.set(false);
                }
            });

        } catch (RejectedExecutionException error) {
            START_QUEUED.set(false);

            System.err.println(
                    "[plague] Could not schedule RPC startup."
            );
        }
    }

    private static void queueStop() {
        if (!STOP_QUEUED.compareAndSet(false, true)) {
            return;
        }

        try {
            RPC_EXECUTOR.execute(() -> {
                try {
                    stopWorker();
                } finally {
                    STOP_QUEUED.set(false);
                }
            });

        } catch (RejectedExecutionException error) {
            STOP_QUEUED.set(false);

            System.err.println(
                    "[plague] Could not schedule RPC shutdown."
            );
        }
    }

    // ------------------------------------------------------------
    // Client creation
    // ------------------------------------------------------------

    private static DiscordIPC createClient() {
        return DiscordIPC.create(
                DiscordIPCConfig.builder()
                        .clientId(APPLICATION_ID)
                        .reconnect(true)
                        .maxReconnectAttempts(0)
                        .build()
        );
    }

    // ------------------------------------------------------------
    // Activity
    // ------------------------------------------------------------

    private static Activity createActivity() {
        return new Activity.Builder()
                .setType(ActivityType.PLAYING)
                .setDetails(CLIENT_NAME)
                .setState(ROLE + " | UID: " + UID)
                .setLargeImage(LARGE_IMAGE, CLIENT_NAME)
                .setSmallImage(SMALL_IMAGE, ROLE)
                .setStartTimestamp(START_TIME)
                .build();
    }

    // ------------------------------------------------------------
    // Startup
    // ------------------------------------------------------------

    private static void startWorker() {
        if (!desiredEnabled) {
            return;
        }

        DiscordIPC existing = discord;

        if (existing != null) {
            if (existing.isConnected()) {
                running = true;
                return;
            }

            discord = null;
            running = false;

            closeClient(existing);
        }

        DiscordIPC client = null;

        try {
            client = createClient();

            client.connect();

            if (!desiredEnabled) {
                clearAndClose(client);
                return;
            }

            var response = client.setActivity(createActivity());

            if (response == null) {
                throw new IllegalStateException(
                        "Discord returned an empty activity response."
                );
            }

            if (!desiredEnabled) {
                clearAndClose(client);
                return;
            }

            discord = client;
            running = true;
            nextRetryAt = 0L;

            System.out.println(
                    "[plague] Discord RPC connected."
            );

            System.out.println(
                    "[plague] Activity response: " + response
            );

        } catch (Throwable error) {
            if (discord == client) {
                discord = null;
            }

            running = false;

            if (client != null) {
                clearAndClose(client);
            }

            if (desiredEnabled) {
                nextRetryAt =
                        System.currentTimeMillis() + RETRY_DELAY;
            }

            System.err.println(
                    "[plague] Discord RPC startup failed:"
            );

            error.printStackTrace();
        }
    }

    // ------------------------------------------------------------
    // Shutdown
    // ------------------------------------------------------------

    private static void stopWorker() {
        if (desiredEnabled) {
            return;
        }

        DiscordIPC client = discord;

        discord = null;
        running = false;

        System.out.println(
                "[plague] Starting Discord activity cleanup..."
        );

        if (client != null) {
            clearAndClose(client);
        } else {
            clearStalePresence();
        }
    }

    // ------------------------------------------------------------
    // Explicit activity cleanup
    // ------------------------------------------------------------

    /**
     * Sends SET_ACTIVITY with:
     *
     * {
     *     "pid": currentProcessId,
     *     "activity": null
     * }
     *
     * jDRPC v1.0.0 does not explicitly include activity=null
     * in its built-in clearActivity() method.
     *
     * We access its existing command executor to send the
     * explicit null value through the established IPC connection.
     */
    private static JsonObject sendExplicitClear(
            DiscordIPC client
    ) throws Exception {

        if (client == null || !client.isConnected()) {
            throw new IllegalStateException(
                    "Discord IPC is not connected."
            );
        }

        Field managerField =
                DiscordIPC.class.getDeclaredField("connectionManager");

        managerField.setAccessible(true);

        ConnectionManager manager =
                (ConnectionManager) managerField.get(client);

        Connection connection = manager.connection();

        if (connection == null) {
            throw new IllegalStateException(
                    "Discord IPC connection is unavailable."
            );
        }

        Field executorField =
                DiscordIPC.class.getDeclaredField("commandExecutor");

        executorField.setAccessible(true);

        CommandExecutor executor =
                (CommandExecutor) executorField.get(client);

        JsonObject args = new JsonObject();

        args.addProperty(
                "pid",
                ProcessId.current()
        );

        args.add(
                "activity",
                JsonNull.INSTANCE
        );

        return executor.execute(
                connection,
                "SET_ACTIVITY",
                args,
                null
        );
    }

    // ------------------------------------------------------------
    // Clearing an old presence
    // ------------------------------------------------------------

    private static void clearStalePresence() {
        if (desiredEnabled) {
            return;
        }

        DiscordIPC temporary = null;

        try {
            System.out.println(
                    "[plague] Connecting to clear stale activity..."
            );

            temporary = createClient();

            temporary.connect();

            if (!desiredEnabled && temporary.isConnected()) {
                JsonObject response = sendExplicitClear(temporary);

                System.out.println(
                        "[plague] Stale activity cleared: " + response
                );
            }

        } catch (Throwable error) {
            System.err.println(
                    "[plague] Stale activity cleanup failed:"
            );

            error.printStackTrace();

        } finally {
            closeClient(temporary);
        }
    }

    // ------------------------------------------------------------
    // Main cleanup
    // ------------------------------------------------------------

    private static void clearAndClose(DiscordIPC client) {
        if (client == null) {
            return;
        }

        try {
            if (!client.isConnected()) {
                System.err.println(
                        "[plague] RPC disconnected before cleanup."
                );

                return;
            }

            JsonObject response;

            try {
                response = sendExplicitClear(client);

            } catch (Throwable explicitError) {
                System.err.println(
                        "[plague] Explicit cleanup failed, trying library fallback:"
                );

                explicitError.printStackTrace();

                response = client.clearActivity();
            }

            System.out.println(
                    "[plague] Discord activity clear response: "
                            + response
            );

        } catch (Throwable error) {
            System.err.println(
                    "[plague] Discord activity clear failed:"
            );

            error.printStackTrace();

        } finally {
            closeClient(client);
        }
    }

    // ------------------------------------------------------------
    // Connection close
    // ------------------------------------------------------------

    private static void closeClient(DiscordIPC client) {
        if (client == null) {
            return;
        }

        try {
            client.close();

            System.out.println(
                    "[plague] Discord IPC connection closed."
            );

        } catch (Throwable error) {
            System.err.println(
                    "[plague] Discord RPC close warning: "
                            + error.getMessage()
            );
        }
    }
}