package docvault.service.account;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** A port that leads to another one. While it is closed, nobody answers there. */
final class Door implements AutoCloseable {

    private static final int WAITING = 50;

    private static final int PART = 16_384;

    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();

    /** These end at the next byte that they send. */
    private final Set<Socket> ending = ConcurrentHashMap.newKeySet();

    private ServerSocket listener;
    private Thread doorman;

    Door(int target) {
        this.listener = listen(0, target);
    }

    int port() {
        return listener.getLocalPort();
    }

    /** The same port now leads to another target. */
    void leadTo(int target) {
        close();
        listener = listen(port(), target);
    }

    /**
     * Whoever is connected now gets no answer any more: the next request ends its connection. A new
     * connection is well. So a server closes a connection that waited too long, and the next
     * request is on its way in the same moment.
     */
    void endTheKeptOnes() {
        ending.addAll(sockets);
    }

    /**
     * Also cuts what is connected. The system gives the port back only when nobody waits at it any
     * more, so this waits for the thread.
     */
    @Override
    public void close() {
        end(listener);
        try {
            doorman.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("The test was stopped", e);
        }
        sockets.forEach(Door::end);
        sockets.clear();
        ending.clear();
    }

    private ServerSocket listen(int port, int target) {
        try {
            // nosemgrep: unencrypted-socket it passes on the bytes of a TLS connection
            ServerSocket opened = new ServerSocket(port, WAITING, InetAddress.getLoopbackAddress());
            doorman = Thread.ofVirtual().start(() -> accept(opened, target));
            return opened;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void accept(ServerSocket opened, int target) {
        while (!opened.isClosed()) {
            try {
                Socket visitor = opened.accept();
                sockets.add(visitor);
                // nosemgrep: unencrypted-socket it passes on the bytes of a TLS connection
                Socket inside = new Socket(InetAddress.getLoopbackAddress(), target);
                sockets.add(inside);
                Thread.ofVirtual().start(() -> pass(visitor, inside));
                Thread.ofVirtual().start(() -> pass(inside, visitor));
            } catch (IOException e) {
                // The door was closed, or the container has ended. The test then sees no answer.
            }
        }
    }

    private void pass(Socket from, Socket to) {
        try (from;
                to) {
            byte[] part = new byte[PART];
            InputStream sent = from.getInputStream();
            for (int length = sent.read(part); length >= 0; length = sent.read(part)) {
                if (ending.contains(from)) {
                    // The end comes before the rest is read. Else the system sends a reset.
                    from.shutdownOutput();
                    sent.transferTo(OutputStream.nullOutputStream());
                    return;
                }
                to.getOutputStream().write(part, 0, length);
            }
        } catch (IOException e) {
            // One side has ended the connection.
        } finally {
            sockets.remove(from);
            ending.remove(from);
        }
    }

    static void end(Closeable part) {
        try {
            part.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
