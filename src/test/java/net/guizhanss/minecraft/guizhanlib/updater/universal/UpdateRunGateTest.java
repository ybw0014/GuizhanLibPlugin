package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class UpdateRunGateTest {
    @Test
    void concurrentAndReusable() throws Exception {
        var gate = new UpdateRunGate();
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a =
                    executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return gate.tryBegin();
                    });
            var b =
                    executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return gate.tryBegin();
                    });
            ready.await();
            start.countDown();
            var first = a.get();
            var second = b.get();
            assertTrue((first == null) != (second == null));
            (first == null ? second : first).close();
            assertNotNull(gate.tryBegin());
        }
    }

    @Test
    void stopInterruptsSleep() throws Exception {
        var gate = new UpdateRunGate();
        var run = gate.tryBegin();
        var entered = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var future =
                    executor.submit(() -> {
                        entered.countDown();
                        assertThrows(
                                InterruptedException.class, () -> run.sleep(Duration.ofDays(1)));
                    });
            entered.await();
            gate.stop();
            future.get();
        }
        assertNull(gate.tryBegin());
    }

    @Test
    void sendSlotsUseElapsedTime() throws Exception {
        var clock = new AtomicLong(1000);
        var waits = new AtomicInteger();
        var gate =
                new UpdateRunGate(
                        clock::get,
                        (monitor, millis) -> {
                            waits.incrementAndGet();
                            clock.addAndGet(millis);
                        });
        var run = gate.tryBegin();
        run.awaitSendSlot();
        clock.addAndGet(599);
        run.awaitSendSlot();
        assertEquals(1600, clock.get());
        assertEquals(1, waits.get());
        clock.addAndGet(600);
        run.awaitSendSlot();
        assertEquals(1, waits.get());
        assertEquals(Duration.ofSeconds(30), run.backoff(1));
        assertEquals(Duration.ofSeconds(60), run.backoff(2));
    }

    @Test
    void stopCancelsAllAndLateRegistration() {
        var gate = new UpdateRunGate();
        var run = gate.tryBegin();
        var count = new AtomicInteger();
        run.registerCancel(() -> {
            throw new IllegalStateException();
        });
        run.registerCancel(count::incrementAndGet);
        gate.stop();
        run.registerCancel(count::incrementAndGet);
        assertEquals(2, count.get());
    }
}
