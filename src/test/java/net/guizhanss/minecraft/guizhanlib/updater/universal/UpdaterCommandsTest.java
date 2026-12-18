package net.guizhanss.minecraft.guizhanlib.updater.universal;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Lease-release behavior of the shared pass execution template. */
class UpdaterCommandsTest {

    @Test
    void leaseIsReleasedWhenNoPolicyIsAvailable() {
        var updater = new UniversalUpdater(); // uninitialized: no policy store
        var lease = updater.gate.tryBegin();
        assertNotNull(lease);
        new UpdaterCommands(updater)
                .executePass(UpdatePass.Mode.CHECK, List.of(), true, null, lease);
        // the lease was released: the gate can begin again
        assertNotNull(updater.gate.tryBegin());
    }

    @Test
    void leaseIsReleasedWhenThePassThrows() {
        var updater = new UniversalUpdater();
        var lease = updater.gate.tryBegin();
        assertNotNull(lease);
        // output rendering fails without a translator; the lease must not be stranded
        assertThrows(
                RuntimeException.class,
                () ->
                        new UpdaterCommands(updater)
                                .executePass(UpdatePass.Mode.AUTO, List.of(), false, null, lease));
        assertNotNull(updater.gate.tryBegin());
    }
}
