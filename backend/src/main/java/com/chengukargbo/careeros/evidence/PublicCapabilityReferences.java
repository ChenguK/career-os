package com.chengukargbo.careeros.evidence;

import java.net.URI;
import java.time.*;
import java.util.*;

/** Optional public research seam. Production has no transport or enabled account. Never applicant evidence. */
public final class PublicCapabilityReferences {
    public record PublicTopic(String id, String name) {
        public PublicTopic {
            if (id == null
                    || !id.matches("[a-z][a-z0-9-]{0,50}")
                    || name == null
                    || !name.matches("[A-Za-z0-9 .+#-]{1,70}")) {
                throw new IllegalArgumentException(
                        "Only registered public capability topics are permitted");
            }
        }
    }

    public record Policy(
            boolean enabled,
            boolean explicitlyAuthorized,
            boolean verifiedZeroDollarHardStop,
            int monthlyUnits,
            int maximumUnitsPerRequest,
            Set<String> allowedTopicIds,
            Set<String> authoritativeHosts) {}

    public record Query(String documentedId, String requestedId, String publicText) {}

    public record Source(String url, String title, String capability, String limitations) {}

    public record Evidence(
            String provider,
            Query query,
            List<Source> sources,
            Instant retrievedAt,
            Instant expiresAt,
            String confidence,
            String reviewStatus) {}

    public record Outcome(String state, Evidence evidence) {}

    public interface Provider {
        String id();

        Policy policy();

        List<Source> search(Query query);
    }

    private final List<Provider> providers;
    private final Map<String, PublicTopic> topics;
    private final Clock clock;
    private final Map<String, Evidence> cache = new HashMap<>();
    private final Map<String, Integer> used = new HashMap<>();
    private YearMonth month;

    public PublicCapabilityReferences() {
        this(List.of(), List.of(), Clock.systemUTC());
    }

    public PublicCapabilityReferences(
            List<Provider> providers, List<PublicTopic> publicTopics, Clock clock) {
        this.providers = List.copyOf(providers);
        this.clock = clock;
        this.topics = new HashMap<>();
        publicTopics.forEach(t -> this.topics.put(t.id(), t));
        month = YearMonth.now(clock);
    }

    public synchronized Outcome research(String documented, String requested) {
        if (Objects.equals(documented, requested)) {
            return new Outcome("IDENTICAL_TOPIC", null);
        }
        var from = topics.get(documented);
        var to = topics.get(requested);
        if (from == null || to == null) {
            return new Outcome("UNKNOWN_PUBLIC_TOPIC", null);
        }
        String key = documented + ":" + requested;
        var saved = cache.get(key);
        if (saved != null && saved.expiresAt().isAfter(clock.instant())) {
            return new Outcome("CACHED_PENDING_REVIEW", saved);
        }
        if (!month.equals(YearMonth.now(clock))) {
            used.clear();
            month = YearMonth.now(clock);
        }
        // A disabled/unsafe provider never silently falls through to another account or a paid
        // service.
        var selected = providers.stream().filter(p -> p.policy().enabled()).findFirst();
        if (selected.isEmpty()) {
            return new Outcome("EXTERNAL_LOOKUP_DISABLED", null);
        }
        var provider = selected.get();
        var policy = provider.policy();
        if (!policy.explicitlyAuthorized()
                || !policy.verifiedZeroDollarHardStop()
                || !policy.allowedTopicIds().containsAll(Set.of(documented, requested))
                || policy.maximumUnitsPerRequest() < 1
                || policy.monthlyUnits() < 1) {
            return new Outcome("ZERO_SPEND_OR_SCOPE_UNVERIFIED", null);
        }
        int count = used.getOrDefault(provider.id(), 0);
        if (count + policy.maximumUnitsPerRequest() > policy.monthlyUnits()) {
            return new Outcome("QUOTA_EXHAUSTED", null);
        }
        used.put(provider.id(), count + policy.maximumUnitsPerRequest());
        var query =
                new Query(
                        documented,
                        requested,
                        from.name()
                                + " and "
                                + to.name()
                                + " shared capabilities and differences official documentation");
        List<Source> sources;
        try {
            sources =
                    provider.search(query).stream()
                            .filter(s -> safe(s, policy.authoritativeHosts()))
                            .limit(3)
                            .toList();
        } catch (RuntimeException unavailable) {
            return new Outcome("PUBLIC_REFERENCE_UNAVAILABLE", null);
        }
        if (sources.isEmpty()) {
            return new Outcome("NO_AUTHORITATIVE_REFERENCE", null);
        }
        var evidence =
                new Evidence(
                        provider.id(),
                        query,
                        sources,
                        clock.instant(),
                        clock.instant().plus(Duration.ofDays(30)),
                        "UNASSESSED",
                        "PENDING_CURATED_REVIEW");
        cache.put(key, evidence);
        return new Outcome("REVIEW_REQUIRED", evidence);
    }

    private boolean safe(Source source, Set<String> hosts) {
        try {
            var url = URI.create(source.url());
            return "https".equals(url.getScheme())
                    && hosts.contains(url.getHost())
                    && url.getUserInfo() == null
                    && url.getQuery() == null
                    && url.getFragment() == null
                    && source.title() != null
                    && source.title().length() <= 240
                    && source.capability() != null
                    && source.capability().length() <= 1000
                    && source.limitations() != null
                    && source.limitations().length() <= 1000;
        } catch (RuntimeException invalid) {
            return false;
        }
    }
}
