package com.chengukargbo.careeros.generation;

import java.net.URI;
import java.util.*;

/** Stable identity shared by URL intake and official source adapters; suffixes never change job identity. */
public record HostedPostingIdentity(
        String provider, String board, String id, String postingUrl, String applicationUrl) {
    public static Optional<HostedPostingIdentity> from(URI u) {
        if (!"https".equals(u.getScheme())
                || u.getHost() == null
                || u.getUserInfo() != null
                || (u.getPort() != -1 && u.getPort() != 443)) {
            return Optional.empty();
        }
        String host = u.getHost().toLowerCase(Locale.ROOT), path = u.getPath();
        String[] p = path.split("/");
        if ((host.equals("jobs.lever.co") || host.equals("jobs.eu.lever.co"))
                && path.matches("/[A-Za-z0-9_-]+/[0-9a-fA-F-]{36}(?:/apply)?/?")) {
            String root = "https://" + host + "/" + p[1] + "/" + p[2].toLowerCase(Locale.ROOT);
            return Optional.of(
                    new HostedPostingIdentity(
                            "LEVER", p[1], p[2].toLowerCase(Locale.ROOT), root, root + "/apply"));
        }
        if (host.equals("jobs.ashbyhq.com")
                && path.matches("/[A-Za-z0-9_-]+/[0-9a-fA-F-]{36}(?:/application)?/?")) {
            String root = "https://" + host + "/" + p[1] + "/" + p[2].toLowerCase(Locale.ROOT);
            return Optional.of(
                    new HostedPostingIdentity(
                            "ASHBY",
                            p[1],
                            p[2].toLowerCase(Locale.ROOT),
                            root,
                            root + "/application"));
        }
        if (Set.of("boards.greenhouse.io", "job-boards.greenhouse.io").contains(host)
                && path.matches("/[A-Za-z0-9_-]+/jobs/[0-9]+/?")) {
            String root = "https://job-boards.greenhouse.io/" + p[1] + "/jobs/" + p[3];
            return Optional.of(new HostedPostingIdentity("GREENHOUSE", p[1], p[3], root, root));
        }
        return Optional.empty();
    }

    public String key() {
        return provider + ":" + board + ":" + id;
    }
}
