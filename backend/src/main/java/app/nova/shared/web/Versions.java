package app.nova.shared.web;

import app.nova.shared.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** Optimistic concurrency over HTTP: ETag carries the entity version; If-Match must match it when sent. */
public final class Versions {

    private Versions() {}

    public static String etag(long version) {
        return "\"" + version + "\"";
    }

    public static void checkIfMatch(String ifMatch, long currentVersion) {
        if (ifMatch == null || ifMatch.isBlank() || ifMatch.equals("*")) return;
        if (!ifMatch.trim().equals(etag(currentVersion))) {
            throw new ApiException(HttpStatus.PRECONDITION_FAILED, "stale-version", "This item was changed elsewhere. Reload and try again.");
        }
    }

    public static <T> ResponseEntity<T> withEtag(T body, long version) {
        return ResponseEntity.ok().eTag(etag(version)).body(body);
    }
}
