package com.chengukargbo.careeros.generation;

import org.springframework.stereotype.Component;

import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.Set;

/** GET-only, fixed official hosts. Never follows a redirect or sends applicant data. */
@Component
public class PublicPostingHttp {
    private static final Set<String> HOSTS =
            Set.of(
                    "api.ashbyhq.com",
                    "jobs.ashbyhq.com",
                    "boards-api.greenhouse.io",
                    "api.lever.co",
                    "api.eu.lever.co",
                    "jobs.lever.co",
                    "jobs.eu.lever.co");

    public static void validate(URI uri) {
        if (!"https".equals(uri.getScheme())
                || !HOSTS.contains(uri.getHost())
                || uri.getUserInfo() != null
                || uri.getPort() != -1
                || uri.getFragment() != null
                || uri.getPath().contains("%")
                || uri.getPath().contains("..")) {
            throw new IllegalArgumentException("Unsupported official posting destination");
        }
    }

    static boolean publicAddress(InetAddress a) {
        byte[] b = a.getAddress();
        int first = b[0] & 255, second = b[1] & 255;
        return !a.isAnyLocalAddress()
                && !a.isLoopbackAddress()
                && !a.isLinkLocalAddress()
                && !a.isSiteLocalAddress()
                && !a.isMulticastAddress()
                && !(b.length == 4
                        && (first == 0
                                || first >= 224
                                || (first == 100 && second >= 64 && second <= 127)
                                || (first == 198 && (second == 18 || second == 19 || second == 51))
                                || (first == 192 && second == 0)
                                || (first == 203 && second == 0)))
                && !(b.length == 16 && (first & 254) == 252);
    }

    public String get(URI uri) throws Exception {
        validate(uri);
        var addresses = InetAddress.getAllByName(uri.getHost());
        if (addresses.length == 0) {
            throw new IllegalArgumentException("Posting address unavailable");
        }
        for (var a : addresses) {
            if (!publicAddress(a)) {
                throw new IllegalArgumentException("Posting resolved to a non-public address");
            }
        }
        var client =
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(10))
                        .followRedirects(HttpClient.Redirect.NEVER)
                        .build();
        var response =
                client.send(
                        HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(20))
                                .header("Accept", "application/json,text/html")
                                .GET()
                                .build(),
                        HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            if (response.statusCode() == 404 || response.statusCode() == 410) {
                throw new PostingUnavailable();
            }
            if (response.statusCode() != 200) {
                throw new IllegalStateException(
                        "Public posting unavailable; redirects and authentication are not followed");
            }
            byte[] bytes = body.readNBytes(4_000_001);
            if (bytes.length > 4_000_000) {
                throw new IllegalStateException("Posting exceeds size limit");
            }
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    public static class PostingUnavailable extends RuntimeException {}
}
