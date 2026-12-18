package net.guizhanss.minecraft.guizhanlib.updater.universal;

import java.math.BigInteger;
import java.util.regex.Pattern;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import lombok.experimental.UtilityClass;

/** Compares candidate versions conservatively when available metadata is compatible. */
@UtilityClass
public final class VersionOrder {
    private static final Pattern WORD_PREFIX = Pattern.compile("(?i)^[a-z]+[-_ ](?=\\d)");
    private static final Pattern VERSION =
            Pattern.compile(
                    "([0-9]+(?:\\.[0-9]+)*)(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");
    private static final Pattern JAR =
            Pattern.compile(
                    "^(.+?)-([0-9]+(?:\\.[0-9]+)*(?:-[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?)\\.jar$");
    private static final Pattern BUILD_NAME =
            Pattern.compile("(?i)^Build\\s+(\\d+)\\s+\\(git\\s+[^)]+\\)$");

    /** Whether a candidate is newer, not newer, or cannot be compared. */
    public enum Order {
        /** The candidate is newer than the local version. */
        NEWER,
        /** The candidate is not newer than the local version. */
        NOT_NEWER,
        /** The versions cannot be compared reliably. */
        UNKNOWN
    }

    /**
     * Tries matching JAR names, then version metadata, then a recognized build name. The local
     * description version takes precedence over the local JAR version.
     *
     * @param remoteFileName candidate JAR name
     * @param dataVersion candidate version metadata
     * @param dataName candidate display name
     * @param localJarName installed JAR name
     * @param descriptionVersion installed plugin version
     * @return comparison, or unknown if no compatible version can be determined
     */
    @Nonnull
    @SuppressWarnings("NullAway") // localJarMatches implies localJar != null
    public static Order compare(
            @Nullable String remoteFileName,
            @Nullable String dataVersion,
            @Nullable String dataName,
            @Nullable String localJarName,
            @Nullable String descriptionVersion) {
        var localJar = localJarName == null ? null : JAR.matcher(localJarName);
        boolean localJarMatches = localJar != null && localJar.matches();
        String local = null;
        if (descriptionVersion != null && !descriptionVersion.isBlank()) {
            local = normalize(descriptionVersion);
            if (local == null) {
                // dev builds: "Build 123 (git abc)" compares by build number
                var buildName = BUILD_NAME.matcher(descriptionVersion.trim());
                if (buildName.matches()) local = buildName.group(1);
            }
        }
        if (local == null && localJarMatches) local = normalize(localJar.group(2));
        if (local == null) return Order.UNKNOWN;
        if (remoteFileName != null && localJarMatches) {
            var remoteJar = JAR.matcher(remoteFileName);
            if (remoteJar.matches() && remoteJar.group(1).equals(localJar.group(1))) {
                Order result = compareVersions(remoteJar.group(2), local);
                if (result != Order.UNKNOWN) return result;
            }
        }
        Order result = compareVersions(dataVersion, local);
        if (result != Order.UNKNOWN) return result;
        if (dataName != null) {
            var name = BUILD_NAME.matcher(dataName.trim());
            if (name.matches()) return compareVersions(name.group(1), local);
        }
        return Order.UNKNOWN;
    }

    /**
     * Compares compatible numeric or version-formatted values.
     *
     * @param remote candidate version
     * @param local installed version
     * @return comparison, or unknown for invalid or incompatible values
     */
    static Order compareVersions(@Nullable String remote, @Nullable String local) {
        String r = normalize(remote), l = normalize(local);
        if (r == null || l == null || NUMBER.matcher(r).matches() != NUMBER.matcher(l).matches())
            return Order.UNKNOWN;
        return needsUpdate(r, l) ? Order.NEWER : Order.NOT_NEWER;
    }

    @Nullable private static String normalize(@Nullable String version) {
        if (version == null) return null;
        String v = WORD_PREFIX.matcher(version.trim()).replaceFirst("");
        return VERSION.matcher(v).matches() ? v : null;
    }

    private static boolean needsUpdate(String remote, String local) {
        var r = VERSION.matcher(remote);
        var l = VERSION.matcher(local);
        if (!r.matches() || !l.matches()) return !remote.equals(local);
        var a = r.group(1).split("\\.");
        var b = l.group(1).split("\\.");
        for (int i = 0; i < Math.max(a.length, b.length); i++) {
            int cmp =
                    number(i < a.length ? a[i] : "0").compareTo(number(i < b.length ? b[i] : "0"));
            if (cmp != 0) return cmp > 0;
        }
        String rp = r.group(2), lp = l.group(2);
        if (rp == null || lp == null) return rp == null && lp != null;
        a = rp.split("\\.");
        b = lp.split("\\.");
        for (int i = 0; i < Math.min(a.length, b.length); i++) {
            boolean an = NUMBER.matcher(a[i]).matches(), bn = NUMBER.matcher(b[i]).matches();
            int cmp =
                    an && bn
                            ? number(a[i]).compareTo(number(b[i]))
                            : an != bn ? (an ? -1 : 1) : a[i].compareTo(b[i]);
            if (cmp != 0) return cmp > 0;
        }
        return a.length > b.length;
    }

    private static BigInteger number(String value) {
        return new BigInteger(value);
    }
}
