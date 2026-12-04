package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.jobs.RemoteType;

import org.springframework.stereotype.Component;

import tools.jackson.databind.*;

import java.io.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.*;
import java.util.*;

import javax.swing.text.html.*;
import javax.swing.text.html.parser.ParserDelegator;

/** Public GET discovery only. Lever submission is deliberately not implemented. */
@Component
public class HostedJobPostingSource implements OfficialJobPostingSource {
    private final PublicPostingHttp http;
    private final ObjectMapper json;

    public HostedJobPostingSource(PublicPostingHttp http, ObjectMapper json) {
        this.http = http;
        this.json = json;
    }

    public boolean supports(URI u) {
        return HostedPostingIdentity.from(u).filter(i -> !i.provider().equals("ASHBY")).isPresent();
    }

    public Posting retrieve(URI u) {
        return discover(u);
    }

    public Posting discover(URI u) {
        var i =
                HostedPostingIdentity.from(u)
                        .filter(v -> !v.provider().equals("ASHBY"))
                        .orElseThrow();
        try {
            if (i.provider().equals("LEVER")) {
                String host =
                        u.getHost().equals("jobs.eu.lever.co") ? "api.eu.lever.co" : "api.lever.co";
                String source = "https://" + host + "/v0/postings/" + i.board() + "/" + i.id();
                var job = json.readTree(http.get(URI.create(source)));
                if (!i.id().equals(job.path("id").asText())
                        || !same(i, job.path("hostedUrl").asText())
                        || !same(i, job.path("applyUrl").asText())) {
                    throw new IllegalArgumentException("Posting identity mismatch");
                }
                String title = job.path("text").asText(),
                        body = job.path("descriptionPlain").asText("");
                for (var section : job.path("lists")) {
                    body +=
                            "\n"
                                    + section.path("text").asText("")
                                    + "\n"
                                    + plain(section.path("content").asText(""));
                }
                body +=
                        "\n"
                                + job.path("additionalPlain").asText("")
                                + "\n"
                                + job.path("salaryDescriptionPlain").asText("");
                String company = null;
                try {
                    company =
                            employerTitle(
                                    http.get(URI.create(i.postingUrl())), title, " - ", false);
                } catch (Exception unavailable) {
                    /* Metadata remains useful; do not invent an employer name. */
                }
                var salary = job.path("salaryRange");
                var details =
                        new Details(
                                company,
                                "LEVER",
                                i.id(),
                                i.applicationUrl(),
                                nullable(job.path("categories").path("location")),
                                arrangement(job.path("workplaceType").asText()),
                                nullable(job.path("categories").path("commitment")),
                                amount(salary, "min"),
                                amount(salary, "max"),
                                currency(salary.path("currency").asText()),
                                nullable(salary.path("interval")),
                                null);
                return checked(new Posting(source, i.postingUrl(), title, body.strip(), details));
            }
            String source =
                    "https://boards-api.greenhouse.io/v1/boards/"
                            + i.board()
                            + "/jobs/"
                            + i.id()
                            + "?pay_transparency=true";
            var job = json.readTree(http.get(URI.create(source)));
            if (!i.id().equals(job.path("id").asText())) {
                throw new IllegalArgumentException("Posting identity mismatch");
            }
            String company = nullable(job.path("company_name"));
            if (company == null) {
                company =
                        nullable(
                                json.readTree(
                                                http.get(
                                                        URI.create(
                                                                "https://boards-api.greenhouse.io/v1/boards/"
                                                                        + i.board())))
                                        .path("name"));
            }
            var ranges = job.path("pay_input_ranges");
            var salary =
                    ranges.isArray() && ranges.size() == 1
                            ? ranges.get(0)
                            : json.createObjectNode();
            BigDecimal min = amount(salary, "min_cents"), max = amount(salary, "max_cents");
            String body = plain(job.path("content").asText());
            var details =
                    new Details(
                            company,
                            "GREENHOUSE",
                            i.id(),
                            i.applicationUrl(),
                            nullable(job.path("location").path("name")),
                            RemoteType.UNKNOWN,
                            null,
                            min == null ? null : min.movePointLeft(2),
                            max == null ? null : max.movePointLeft(2),
                            currency(salary.path("currency_type").asText()),
                            nullable(salary.path("blurb")),
                            date(job.path("first_published").asText()));
            return checked(
                    new Posting(source, i.postingUrl(), job.path("title").asText(), body, details));
        } catch (PublicPostingHttp.PostingUnavailable absent) {
            throw absent;
        } catch (Exception invalid) {
            throw new IllegalStateException(
                    "CareerOS could not verify this public posting. Retry or add the job details manually.",
                    invalid);
        }
    }

    static boolean same(HostedPostingIdentity expected, String url) {
        try {
            return HostedPostingIdentity.from(URI.create(url))
                    .map(v -> v.key().equals(expected.key()))
                    .orElse(false);
        } catch (Exception invalid) {
            return false;
        }
    }

    static Posting checked(Posting p) {
        if (p.title() == null
                || p.title().isBlank()
                || p.title().length() > 200
                || p.text() == null
                || p.text().length() < 100
                || p.text().length() > 200000) {
            throw new IllegalArgumentException("Incomplete posting");
        }
        return p;
    }

    static String nullable(JsonNode n) {
        String v = n.isString() ? n.asText().strip() : "";
        return v.isBlank() ? null : v;
    }

    static BigDecimal amount(JsonNode n, String key) {
        try {
            var v = n.path(key);
            if (!v.isNumber()) {
                return null;
            }
            var d = new BigDecimal(v.asText());
            return d.signum() < 0 || d.precision() > 12 ? null : d;
        } catch (Exception invalid) {
            return null;
        }
    }

    static String currency(String v) {
        return v.matches("[A-Z]{3}") ? v : null;
    }

    static LocalDate date(String v) {
        try {
            return OffsetDateTime.parse(v).toLocalDate();
        } catch (Exception unknown) {
            return null;
        }
    }

    static RemoteType arrangement(String v) {
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "remote" -> RemoteType.REMOTE;
            case "hybrid" -> RemoteType.HYBRID;
            case "onsite", "on-site" -> RemoteType.ONSITE;
            default -> RemoteType.UNKNOWN;
        };
    }

    static String employerTitle(String html, String role, String delimiter, boolean roleFirst) {
        var match = java.util.regex.Pattern.compile("(?is)<title[^>]*>(.*?)</title>").matcher(html);
        if (!match.find()) {
            return null;
        }
        String title = plain(match.group(1)),
                edge = roleFirst ? role + delimiter : delimiter + role;
        String name =
                roleFirst && title.startsWith(edge)
                        ? title.substring(edge.length())
                        : !roleFirst && title.endsWith(edge)
                                ? title.substring(0, title.length() - edge.length())
                                : null;
        return name != null && !name.isBlank() && name.length() <= 200 ? name : null;
    }

    /** Decode employer HTML without executing scripts; retain section boundaries for eligibility. */
    static String plain(String html) {
        String result = html;
        for (int pass = 0; pass < 2; pass++) {
            var text = new StringBuilder();
            try {
                new ParserDelegator()
                        .parse(
                                new StringReader(result),
                                new HTMLEditorKit.ParserCallback() {
                                    private boolean skip;

                                    public void handleStartTag(
                                            HTML.Tag t,
                                            javax.swing.text.MutableAttributeSet a,
                                            int p) {
                                        if (t == HTML.Tag.SCRIPT || t == HTML.Tag.STYLE) {
                                            skip = true;
                                        }
                                        if (t.breaksFlow()) {
                                            text.append('\n');
                                        }
                                    }

                                    public void handleEndTag(HTML.Tag t, int p) {
                                        if (t == HTML.Tag.SCRIPT || t == HTML.Tag.STYLE) {
                                            skip = false;
                                        }
                                        if (t.breaksFlow()) {
                                            text.append('\n');
                                        }
                                    }

                                    public void handleSimpleTag(
                                            HTML.Tag t,
                                            javax.swing.text.MutableAttributeSet a,
                                            int p) {
                                        if (t == HTML.Tag.BR) {
                                            text.append('\n');
                                        }
                                    }

                                    public void handleText(char[] data, int p) {
                                        if (!skip) {
                                            text.append(data).append(' ');
                                        }
                                    }
                                },
                                true);
            } catch (IOException impossible) {
                throw new IllegalStateException(impossible);
            }
            result = text.toString().replaceAll("[ \\t]+", " ").replaceAll(" *\\n *", "\n").strip();
            if (!result.contains("<")) {
                break;
            }
        }
        return result;
    }
}
