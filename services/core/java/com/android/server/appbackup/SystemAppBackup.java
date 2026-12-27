/*
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.server.appbackup;

import static android.app.appbackup.AppDataBackupRestoreManager.DATA_TYPE_DOLBY;
import static android.app.appbackup.AppDataBackupRestoreManager.DATA_TYPE_GAME_SPACE;
import static android.app.appbackup.AppDataBackupRestoreManager.DATA_TYPE_GAME_TUNING;
import static android.app.appbackup.AppDataBackupRestoreManager.DATA_TYPE_HOME_SCREEN;
import static android.app.appbackup.AppDataBackupRestoreManager.DATA_TYPE_SANDBOX;
import static com.android.server.appbackup.SwiftBackupArchive.require;

import android.app.appbackup.BackupResult;
import android.content.ContentProviderClient;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.os.Bundle;
import android.os.DeadObjectException;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Slog;

import libcore.io.IoUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Data that its own app saves to and restores from one file, through a provider. */
final class SystemAppBackup {
    private static final String TAG = "SystemAppBackup";
    private static final String KIND = "app-file";
    private static final long CALL_TIMEOUT_MS = 2 * 60 * 1000;
    private static final int WAIT_MS = 500;
    private static final int WRITER_TIMEOUT_MS = 5000;

    /** Packages with a call that has not returned, also one that nobody waits for any more. */
    private static final Set<String> RUNNING = ConcurrentHashMap.newKeySet();

    record App(String label, String packageName, String authority, boolean mainUserOnly) {}

    private static final Map<Integer, App> APPS = Map.of(
            DATA_TYPE_HOME_SCREEN, new App("Home screen", "com.google.android.apps.nexuslauncher",
                    "com.google.android.apps.nexuslauncher.databackup", false),
            DATA_TYPE_SANDBOX, new App("Sandbox", "com.crdroid.sandbox",
                    "com.crdroid.sandbox.databackup", true),
            DATA_TYPE_GAME_SPACE, new App("Game Space", "io.chaldeaprjkt.gamespace",
                    "io.chaldeaprjkt.gamespace.databackup", false),
            DATA_TYPE_GAME_TUNING, new App("Game Tuning", "io.github.miner7222.gametuning",
                    "io.github.miner7222.gametuning.databackup", false),
            DATA_TYPE_DOLBY, new App("Dolby Atmos", "org.lunaris.dolby",
                    "org.lunaris.dolby.databackup", false));

    /** Returns the app that owns the data type, or null if the service handles it itself. */
    static App app(int type) { return APPS.get(type); }

    static void backup(Context context, App app, SystemDataArchive.Writer writer,
            SystemDataArchive.Check check) throws IOException, JSONException {
        Bundle reply = call(context, app, "backup", null, check);
        try (ParcelFileDescriptor file = file(reply)) {
            // The size is -1 for anything but a regular file, which could block the read.
            require(file != null && file.getStatSize() > 0, app.label() + " returned no backup file");
            JSONObject row = writer.blob(new FileInputStream(file.getFileDescriptor()));
            row.put("kind", KIND);
            writer.row(row);
        }
    }

    static void validate(JSONObject row, SystemDataArchive archive, SystemDataArchive.Check check)
            throws IOException, JSONException {
        require(row.getString("kind").equals(KIND), "Wrong system backup category");
        archive.validateBlob(row, check);
    }

    /** Restores a validated archive. Once the app has the call, cancelling has no effect. */
    static BackupResult restore(Context context, App app, SystemDataArchive archive,
            SystemDataArchive.Check check) throws IOException {
        String[] blob = {null};
        archive.visit(row -> blob[0] = row.getString("file"), check);
        // Reliable, so that an app that reads to the end sees an error if the file was cut off.
        ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createReliablePipe();
        AtomicBoolean stop = new AtomicBoolean();
        AtomicBoolean sent = new AtomicBoolean();
        Thread writer = new Thread(() -> write(archive, blob[0], pipe[1], stop, sent),
                "AppDataBackupPipe");
        Bundle reply;
        try {
            Bundle extras = new Bundle();
            extras.putParcelable("file", pipe[0]);
            writer.start();
            reply = call(context, app, "restore", extras, check);
            // Whatever the app says, it cannot have restored a file that it did not get.
            require(sent.get() && !hasUnread(pipe[0]),
                    app.label() + " did not receive the complete backup file");
        } finally {
            stop.set(true);
            IoUtils.closeQuietly(pipe[0]);
            // The writer reads from the archive, which the caller closes next.
            try { writer.join(WRITER_TIMEOUT_MS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            // A writer that still runs closes its end itself; the descriptor must not be reused
            // under it.
            if (!writer.isAlive()) IoUtils.closeQuietly(pipe[1]);
        }
        int failed = reply.getInt("failed");
        return failed > 0 ? BackupResult.partial(failed + " entries could not be restored")
                : BackupResult.ok();
    }

    private static boolean hasUnread(ParcelFileDescriptor pipe) throws IOException {
        StructPollfd poll = new StructPollfd();
        poll.fd = pipe.getFileDescriptor();
        poll.events = (short) OsConstants.POLLIN;
        try {
            Os.poll(new StructPollfd[] {poll}, 0);
        } catch (ErrnoException e) {
            throw e.rethrowAsIOException();
        }
        return (poll.revents & OsConstants.POLLIN) != 0;
    }

    /** Never blocks on the pipe, so that an app that stops reading cannot hold the thread. */
    private static void write(SystemDataArchive archive, String blob, ParcelFileDescriptor pipe,
            AtomicBoolean stop, AtomicBoolean sent) {
        try (InputStream in = archive.openBlob(blob)) {
            FileDescriptor fd = pipe.getFileDescriptor();
            IoUtils.setBlocking(fd, false);
            StructPollfd poll = new StructPollfd();
            poll.fd = fd;
            poll.events = (short) OsConstants.POLLOUT;
            StructPollfd[] polls = {poll};
            byte[] buffer = new byte[65536];
            int count;
            while ((count = in.read(buffer)) != -1) {
                int offset = 0;
                while (offset < count) {
                    if (stop.get()) throw new IOException("Nobody waits for the file any more");
                    if (Os.poll(polls, WAIT_MS) == 0) continue;
                    offset += Os.write(fd, buffer, offset, count - offset);
                }
            }
            // Before the app can see the end of the file and reply.
            sent.set(true);
            pipe.close();
        } catch (IOException | ErrnoException | RuntimeException e) {
            // The app closes the pipe early when it refuses the file; its reply says why.
            Slog.w(TAG, "Restore file was not sent completely", e);
            try { pipe.closeWithError("The backup file was not sent completely"); }
            catch (IOException ignored) {}
        }
    }

    /**
     * Calls the provider on its own thread, because a binder call can be neither interrupted nor
     * limited in time. Whoever sets {@code claimed} first decides whether the call is made at all.
     * A call that never returns keeps its thread, so there is only one for each package.
     */
    private static Bundle call(Context context, App app, String method, Bundle extras,
            SystemDataArchive.Check check) throws IOException {
        boolean restore = extras != null;
        AtomicBoolean claimed = new AtomicBoolean();
        CompletableFuture<Bundle> result = new CompletableFuture<>();
        Thread thread = new Thread(() -> {
            try {
                Bundle reply = send(context, app, method, extras, check, claimed);
                if (!result.complete(reply)) IoUtils.closeQuietly(file(reply));
            } catch (IOException | RemoteException | RuntimeException e) {
                result.completeExceptionally(e);
            }
        }, "AppDataBackupCall");
        require(RUNNING.add(app.packageName()),
                app.label() + " is still busy with an earlier backup or restore");
        boolean started = false;
        try {
            thread.start();
            started = true;
        } finally {
            if (!started) RUNNING.remove(app.packageName());
        }

        long deadline = SystemClock.elapsedRealtime() + CALL_TIMEOUT_MS;
        Bundle reply = null;
        try {
            while (!result.isDone()) {
                try {
                    check.run();
                } catch (IOException | RuntimeException e) {
                    // A restore that the app already got goes on, so its result counts.
                    boolean unsent = claimed.compareAndSet(false, true);
                    if (unsent || !restore) throw e;
                }
                if (SystemClock.elapsedRealtime() >= deadline) {
                    boolean unsent = claimed.compareAndSet(false, true);
                    throw new IOException(app.label() + (unsent || !restore
                            ? " did not answer in time"
                            : " did not answer in time and may still be restoring"));
                }
                try { result.get(WAIT_MS, TimeUnit.MILLISECONDS); }
                catch (TimeoutException ignored) {}
            }
            reply = result.get();
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException) throw (IOException) cause;
            throw new IOException(app.label() + (cause instanceof DeadObjectException
                    ? " stopped before it answered" : " failed: " + cause), cause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SystemDataEngine.CancelledException();
        } finally {
            // A reply that nobody waits for any more still carries a descriptor.
            if (reply == null && !result.cancel(false) && !result.isCompletedExceptionally()) {
                IoUtils.closeQuietly(file(result.join()));
            }
        }
        require(reply != null, app.label() + " does not support backups");
        String error = reply.getString("error");
        if (error != null) {
            IoUtils.closeQuietly(file(reply));
            throw new IOException(error);
        }
        return reply;
    }

    /** Returns null without a call if it was given up before; nobody waits for the result then. */
    private static Bundle send(Context context, App app, String method, Bundle extras,
            SystemDataArchive.Check check, AtomicBoolean claimed)
            throws IOException, RemoteException {
        try (ContentProviderClient client = client(context, app)) {
            // Starting the app can take long; the user may have cancelled or switched meanwhile.
            check.run();
            return claimed.compareAndSet(false, true) ? client.call(method, null, extras) : null;
        } finally {
            // Before the result is set, or the next operation could still be refused.
            RUNNING.remove(app.packageName());
        }
    }

    private static ContentProviderClient client(Context context, App app) throws IOException {
        ProviderInfo info = context.getPackageManager().resolveContentProvider(app.authority(), 0);
        require(info != null && info.packageName.equals(app.packageName())
                && info.applicationInfo.isSystemApp(),
                app.label() + " is not installed or does not support backups");
        ContentProviderClient client = context.getContentResolver()
                .acquireUnstableContentProviderClient(app.authority());
        require(client != null, app.label() + " could not be started");
        return client;
    }

    private static ParcelFileDescriptor file(Bundle reply) {
        return reply == null ? null : reply.getParcelable("file", ParcelFileDescriptor.class);
    }
}
