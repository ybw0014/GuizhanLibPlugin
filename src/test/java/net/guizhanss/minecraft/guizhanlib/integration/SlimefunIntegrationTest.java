package net.guizhanss.minecraft.guizhanlib.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class SlimefunIntegrationTest {

    @Test
    void tracksOnlyForkBuildBranches() {
        assertEquals("master", SlimefunIntegration.branchFor("331a7f5-Beta"));
        assertEquals("release", SlimefunIntegration.branchFor("2026.1-release"));
        assertNull(SlimefunIntegration.branchFor("DEV-SNAPSHOT"));
        assertNull(SlimefunIntegration.branchFor("RC-1"));
        assertNull(SlimefunIntegration.branchFor("1.0"));
    }

    @Test
    void comparisonMatchesShaAgainstRemoteName() {
        // same build, remote name drops the branch suffix only
        assertEquals(
                0,
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare(
                        "14a843f-Beta", "master-278", "14a843f-Beta"));
        assertEquals(
                0,
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare(
                        "14a843f-Beta", "master-278", "14a843f"));
        // a newer build of the tracked branch
        assertEquals(
                -1,
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare(
                        "14a843f-Beta", "master-280", "c81f9179-Beta"));
        // release channel: remote name carries no suffix
        assertEquals(
                0,
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare(
                        "2026.1-release", "2026.1", "2026.1"));
        assertEquals(
                -1,
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare(
                        "2026.1-release", "2026.2", "2026.2"));
        // undecidable: missing or incomparable fields
        assertNull(
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare("14a843f-Beta", "master-278", null));
        assertNull(SlimefunIntegration.SLIMEFUN_VERSIONS.compare(null, "2026.1", "2026.1"));
        assertNull(
                SlimefunIntegration.SLIMEFUN_VERSIONS.compare("DEV-SNAPSHOT", "2026.1", "2026.1"));
    }
}
