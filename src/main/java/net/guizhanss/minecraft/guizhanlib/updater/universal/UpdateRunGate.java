package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;

/** Nonblocking single-flight gate with stop-aware pacing and cancellation. */
public final class UpdateRunGate {
    private static final Logger LOGGER = Logger.getLogger("GuizhanLibPlugin");

    /** Operation to cancel when the gate stops. */
    @FunctionalInterface
    public interface Cancelable {
        /** Cancels the pending operation. */
        void cancel();
    }

    /** Lease held for one update run; closing it permits another run. */
    @ParametersAreNonnullByDefault
    public interface Run extends AutoCloseable {
        /**
         * Waits unless the gate stops.
         *
         * @param duration delay to wait
         * @throws InterruptedException if interrupted or stopped
         */
        void sleep(Duration duration) throws InterruptedException;

        /**
         * Waits for a paced request slot.
         *
         * @throws InterruptedException if interrupted or stopped
         */
        void awaitSendSlot() throws InterruptedException;

        /**
         * Waits for a paced request slot and starts the request before releasing the gate lock.
         *
         * @param action request send action
         * @param <T> send result type
         * @return action result
         * @throws InterruptedException if interrupted or stopped
         */
        <T> T awaitSendSlot(Supplier<T> action) throws InterruptedException;

        /**
         * Selects the rate-limit retry delay.
         *
         * @param attempt failed attempt number
         * @return delay before retrying
         */
        @Nonnull
        Duration backoff(int attempt);

        /**
         * Indicates whether the gate has stopped.
         *
         * @return whether the gate is stopped
         */
        boolean stopped();

        /**
         * Registers an operation to cancel on stop, or cancels it immediately if stopped.
         *
         * @param cancelable pending operation
         */
        void registerCancel(Cancelable cancelable);

        /**
         * Removes a completed operation from stop cancellation.
         *
         * @param cancelable registered operation
         */
        void unregisterCancel(Cancelable cancelable);

        /** Releases this lease. */
        @Override
        void close();
    }

    /** Wait strategy used while holding the gate monitor. */
    @FunctionalInterface
    interface Waiter {
        /**
         * @throws InterruptedException if interrupted
         */
        void await(Object monitor, long millis) throws InterruptedException;
    }

    private final Supplier<Long> clock;
    private final Waiter waiter;
    private final Set<Cancelable> cancellations = new HashSet<>();
    private boolean stopped;
    private boolean running;
    @Nullable private Long lastSend;

    /** Creates a gate using the system clock. */
    public UpdateRunGate() {
        this(System::currentTimeMillis, Object::wait);
    }

    /**
     * Creates a gate with a supplied clock and wait strategy.
     *
     * @param clock current time in milliseconds
     * @param waiter monitor wait strategy
     */
    UpdateRunGate(Supplier<Long> clock, Waiter waiter) {
        this.clock = clock;
        this.waiter = waiter;
    }

    /**
     * Attempts to acquire a lease without waiting.
     *
     * @return a lease, or null if stopped or already running
     */
    @Nullable public synchronized Run tryBegin() {
        if (stopped || running) return null;
        running = true;
        return new Lease();
    }

    /**
     * Checks whether the gate has stopped accepting runs.
     *
     * @return whether the gate has permanently stopped
     */
    public synchronized boolean stopped() {
        return stopped;
    }

    /**
     * Runs a non-blocking publication decision atomically with respect to {@link #stop()}.
     *
     * @param action action to run when the gate is still active
     * @return the action result, or false when the gate has stopped
     */
    public synchronized boolean callIfActive(@Nonnull BooleanSupplier action) {
        if (stopped) return false;
        return action.getAsBoolean();
    }

    /** Permanently stops new runs, wakes waiters, and cancels registered operations. */
    public void stop() {
        Set<Cancelable> pending;
        synchronized (this) {
            stopped = true;
            notifyAll();
            pending = new HashSet<>(cancellations);
            cancellations.clear();
        }
        for (Cancelable cancelable : pending) {
            try {
                cancelable.cancel();
            } catch (RuntimeException ex) {
                LOGGER.log(Level.WARNING, "Failed to cancel an updater operation on stop", ex);
            }
        }
    }

    private final class Lease implements Run {
        private boolean closed;

        @Override
        public void sleep(Duration duration) throws InterruptedException {
            synchronized (UpdateRunGate.this) {
                long end = clock.get() + duration.toMillis();
                while (true) {
                    if (stopped) throw new InterruptedException("Updater stopped");
                    long remaining = end - clock.get();
                    if (remaining <= 0) return;
                    waiter.await(UpdateRunGate.this, remaining);
                }
            }
        }

        @Override
        public void awaitSendSlot() throws InterruptedException {
            awaitSendSlot(() -> null);
        }

        @Override
        public <T> T awaitSendSlot(Supplier<T> action) throws InterruptedException {
            synchronized (UpdateRunGate.this) {
                while (true) {
                    if (stopped) throw new InterruptedException("Updater stopped");
                    long now = clock.get();
                    long remaining = lastSend == null ? 0 : 600 - (now - lastSend);
                    if (remaining <= 0) {
                        lastSend = now;
                        return action.get();
                    }
                    waiter.await(UpdateRunGate.this, remaining);
                }
            }
        }

        @Override
        public Duration backoff(int attempt) {
            return Duration.ofSeconds(attempt == 1 ? 30 : 60);
        }

        @Override
        public boolean stopped() {
            return UpdateRunGate.this.stopped();
        }

        @Override
        public void registerCancel(Cancelable cancelable) {
            synchronized (UpdateRunGate.this) {
                if (!stopped) {
                    cancellations.add(cancelable);
                    return;
                }
            }
            try {
                cancelable.cancel();
            } catch (RuntimeException ex) {
                LOGGER.log(Level.WARNING, "Failed to cancel a new updater operation", ex);
            }
        }

        @Override
        public void unregisterCancel(Cancelable cancelable) {
            synchronized (UpdateRunGate.this) {
                cancellations.remove(cancelable);
            }
        }

        @Override
        public void close() {
            synchronized (UpdateRunGate.this) {
                if (!closed) {
                    closed = true;
                    running = false;
                }
            }
        }
    }
}
