package net.guizhanss.minecraft.guizhanlib.updater.universal;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.logging.Logger;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import lombok.experimental.UtilityClass;

/**
 * The Resources API protocol: the mapping and latest-version endpoints interpreted for an update
 * run. All endpoint paths are relative to the bound API directory.
 */
@UtilityClass
@ParametersAreNonnullByDefault
public final class ResourcesApi {

    private static final Logger LOGGER = Logger.getLogger("GuizhanLibPlugin");

    /** Distinguishes a mapping, an explicit absence, incomplete data, and service failure. */
    public enum BatchStatus {
        /** A mapping was found. */
        FOUND,
        /** The service reported no mapping. */
        NO_MAPPING,
        /** The response did not contain a complete mapping. */
        INCOMPLETE,
        /** The mapping service was unavailable. */
        UNAVAILABLE
    }

    /**
     * A resolved Resources address.
     *
     * @param slug project slug
     * @param channel channel slug
     */
    public record Mapping(@Nonnull String slug, @Nonnull String channel) {}

    /**
     * Outcome for one requested mapping key.
     *
     * @param status interpretation of the response
     * @param mapping resolved address, or null when not found
     */
    public record BatchOutcome(@Nonnull BatchStatus status, @Nullable Mapping mapping) {}

    /** Distinguishes a candidate, negative responses, incomplete data, and service failure. */
    public enum LatestStatus {
        /** A version candidate was found. */
        FOUND,
        /** No matching version candidate was found. */
        NO_CANDIDATE,
        /** The requested project was not found. */
        PROJECT_MISSING,
        /** The requested channel was not found. */
        CHANNEL_MISSING,
        /** The candidate metadata was incomplete. */
        INCOMPLETE,
        /** The version service was unavailable. */
        UNAVAILABLE
    }

    /**
     * Candidate metadata; fields may be null when no complete candidate was found.
     *
     * @param status interpretation of the response
     * @param id version identifier
     * @param version version string
     * @param name display name
     * @param fileName primary file name
     * @param fileId primary file identifier
     * @param sha256 primary file checksum, if supplied
     * @param external whether the primary file has an external URL
     */
    public record Latest(
            @Nonnull LatestStatus status,
            @Nullable String id,
            @Nullable String version,
            @Nullable String name,
            @Nullable String fileName,
            @Nullable String fileId,
            @Nullable String sha256,
            boolean external) {}

    /**
     * Builds the download endpoint for a candidate, relative to the bound API directory so that a
     * configured path prefix applies the same way as for metadata endpoints.
     *
     * @param bound transport context identifying the API directory
     * @param slug project slug
     * @param latest candidate metadata with a complete primary file
     * @return the download URI, or null when the candidate has no file identifiers
     */
    @SuppressWarnings("NullAway") // check() resolves the slug before downloadUrl is reachable
    @Nullable public static URI downloadUrl(
            ResourcesTransport.Context bound, @Nullable String slug, Latest latest) {
        if (latest.id() == null || latest.fileId() == null) return null;
        return bound.base()
                .resolve(
                        "projects/"
                                + encode(slug)
                                + "/versions/"
                                + encode(latest.id())
                                + "/download/"
                                + encode(latest.fileId()));
    }

    /**
     * Resolves distinct legacy keys; only explicit per-key nulls denote missing mappings. Missing
     * or malformed entries are incomplete, not negative results. HTTP 429 is retried up to twice.
     *
     * @param bound transport context
     * @param keys legacy mapping keys
     * @param run optional cancellable run
     * @return outcomes in first-seen key order
     */
    @Nonnull
    public static Map<String, BatchOutcome> resolveBatch(
            ResourcesTransport.Context bound, List<String> keys, @Nullable UpdateRunGate.Run run) {
        List<String> distinct = new ArrayList<>(new LinkedHashSet<>(keys));
        Map<String, BatchOutcome> results = new LinkedHashMap<>();
        for (int start = 0; start < distinct.size(); start += 100) {
            List<String> chunk = distinct.subList(start, Math.min(start + 100, distinct.size()));
            JsonObject body = new JsonObject();
            JsonArray array = new JsonArray();
            chunk.forEach(array::add);
            body.add("keys", array);
            HttpResponse<String> response =
                    request(
                            bound,
                            URI.create("data/guizhan-builds-mappings"),
                            body.toString(),
                            run);
            JsonObject data = null;
            if (response == null) {
                logRequestFailure("mapping request", null);
            } else if (response.statusCode() != 200) {
                logRequestFailure("mapping request HTTP " + response.statusCode(), null);
            } else {
                try {
                    JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
                    if (envelope.get("code").getAsInt() == 0 && envelope.get("data").isJsonObject())
                        data = envelope.getAsJsonObject("data");
                    else logRequestFailure("mapping response", null);
                } catch (RuntimeException ex) {
                    logRequestFailure("mapping response", ex);
                }
            }
            for (String key : chunk) {
                BatchOutcome outcome = new BatchOutcome(BatchStatus.UNAVAILABLE, null);
                if (data != null) {
                    outcome = new BatchOutcome(BatchStatus.INCOMPLETE, null);
                    JsonElement item = data.get(key);
                    if (item != null && item.isJsonNull())
                        outcome = new BatchOutcome(BatchStatus.NO_MAPPING, null);
                    else if (item != null) {
                        try {
                            JsonObject mapping = item.getAsJsonObject();
                            String slug = string(mapping.getAsJsonObject("project"), "slug");
                            String channel = string(mapping.getAsJsonObject("channel"), "slug");
                            if (slug != null && channel != null)
                                outcome =
                                        new BatchOutcome(
                                                BatchStatus.FOUND, new Mapping(slug, channel));
                        } catch (RuntimeException ex) {
                            logRequestFailure("mapping entry for " + key, ex);
                        }
                    }
                }
                results.put(key, outcome);
            }
        }
        return results;
    }

    /**
     * Looks up a candidate, retrying without the Minecraft filter after a negative response. HTTP
     * 404 code 5 is a general no-candidate response; HTTP 429 is retried up to twice.
     *
     * @param bound transport context
     * @param slug project identifier
     * @param channel optional channel filter
     * @param mcVersion optional Minecraft version filter
     * @param run optional cancellable run
     * @return candidate metadata or its failure status
     */
    @Nonnull
    public static Latest latest(
            ResourcesTransport.Context bound,
            @Nullable String slug,
            @Nullable String channel,
            @Nullable String mcVersion,
            @Nullable UpdateRunGate.Run run) {
        Latest result = latestOnce(bound, slug, channel, mcVersion, run);
        return mcVersion != null && result.status() == LatestStatus.NO_CANDIDATE
                ? latestOnce(bound, slug, channel, null, run)
                : result;
    }

    @SuppressWarnings("NullAway") // check() resolves the slug before latest is reachable
    private static Latest latestOnce(
            ResourcesTransport.Context bound,
            @Nullable String slug,
            @Nullable String channel,
            @Nullable String mc,
            @Nullable UpdateRunGate.Run run) {
        String path = "projects/" + encode(slug) + "/versions/latest";
        StringJoiner query = new StringJoiner("&", "?", "");
        if (channel != null) query.add("channel=" + encode(channel));
        if (mc != null) query.add("mc=" + encode(mc));
        if (query.length() > 0) path += query;
        HttpResponse<String> response = request(bound, URI.create(path), null, run);
        if (response == null) return empty(LatestStatus.UNAVAILABLE);
        try {
            JsonObject envelope = JsonParser.parseString(response.body()).getAsJsonObject();
            int code = envelope.get("code").getAsInt();
            if (response.statusCode() == 404)
                return empty(
                        switch (code) {
                            case 5, 5300 -> LatestStatus.NO_CANDIDATE;
                            case 5000 -> LatestStatus.PROJECT_MISSING;
                            case 5200 -> LatestStatus.CHANNEL_MISSING;
                            default -> {
                                logRequestFailure("latest request code " + code, null);
                                yield LatestStatus.UNAVAILABLE;
                            }
                        });
            if (response.statusCode() != 200 || code != 0) {
                logRequestFailure(
                        "latest request HTTP " + response.statusCode() + " code " + code, null);
                return empty(LatestStatus.UNAVAILABLE);
            }
            JsonObject data = envelope.getAsJsonObject("data");
            String id = string(data, "id"),
                    version = string(data, "version"),
                    name = string(data, "name");
            JsonArray files = data.getAsJsonArray("files");
            if (id == null || version == null || files == null || files.isEmpty())
                return empty(LatestStatus.INCOMPLETE);
            JsonObject primary = files.get(0).getAsJsonObject();
            for (JsonElement element : files) {
                JsonObject file = element.getAsJsonObject();
                if (file.has("is_primary") && file.get("is_primary").getAsBoolean()) {
                    primary = file;
                    break;
                }
            }
            String fileName = string(primary, "name"), fileId = string(primary, "id");
            if (fileName == null || fileId == null) return empty(LatestStatus.INCOMPLETE);
            String sha256 =
                    primary.has("checksum") && primary.get("checksum").isJsonObject()
                            ? string(primary.getAsJsonObject("checksum"), "sha256")
                            : null;
            String externalUrl = string(primary, "external_url");
            return new Latest(
                    LatestStatus.FOUND,
                    id,
                    version,
                    name,
                    fileName,
                    fileId,
                    sha256,
                    externalUrl != null);
        } catch (RuntimeException ex) {
            logRequestFailure("latest version response", ex);
            return empty(LatestStatus.INCOMPLETE);
        }
    }

    private static Latest empty(LatestStatus status) {
        return new Latest(status, null, null, null, null, null, null, false);
    }

    // network/protocol failures degrade to generic FAILED results; the log keeps the cause
    private static void logRequestFailure(String what, @Nullable Throwable ex) {
        LOGGER.warning(
                "Updater API "
                        + what
                        + " failed ("
                        + (ex == null ? "unknown" : ex.getClass().getSimpleName())
                        + ")");
    }

    @Nullable private static String string(JsonObject object, String key) {
        if (object == null
                || !object.has(key)
                || !object.get(key).isJsonPrimitive()
                || !object.get(key).getAsJsonPrimitive().isString()) return null;
        String value = object.get(key).getAsString();
        return value.isBlank() ? null : value;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    @Nullable private static HttpResponse<String> request(
            ResourcesTransport.Context bound,
            URI uri,
            @Nullable String body,
            @Nullable UpdateRunGate.Run run) {
        try {
            for (int attempt = 1; attempt <= 3; attempt++) {
                HttpResponse<String> response =
                        body == null ? bound.get(uri, run) : bound.postJson(uri, body, run);
                if (response.statusCode() != 429 || attempt == 3) return response;
                if (run != null) run.sleep(run.backoff(attempt));
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ex) {
            logRequestFailure("request", ex);
        }
        return null;
    }
}
