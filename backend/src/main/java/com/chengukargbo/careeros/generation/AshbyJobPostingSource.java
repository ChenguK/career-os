package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Component;

import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.*;
import java.util.*;

@Component
public class AshbyJobPostingSource implements OfficialJobPostingSource {
    interface Fetch {
        String get(URI uri) throws Exception;
    }

    private final ObjectMapper json;
    private final Fetch fetch;

    @org.springframework.beans.factory.annotation.Autowired
    public AshbyJobPostingSource(ObjectMapper json, PublicPostingHttp http) {
        this(json, http::get);
        this.publicHttp = http;
    }

    AshbyJobPostingSource(ObjectMapper json, Fetch fetch) {
        this.json = json;
        this.fetch = fetch;
    }

    public boolean supports(URI url) {
        return "https".equals(url.getScheme())
                && "jobs.ashbyhq.com".equals(url.getHost())
                && url.getPort() == -1
                && url.getUserInfo() == null
                && url.getPath().matches("/[A-Za-z0-9_-]+/[0-9a-fA-F-]{36}(?:/application)?/?");
    }

    private PublicPostingHttp publicHttp;

    public Posting discover(URI posting) {
        return retrieve(posting, true);
    }

    public Posting retrieve(URI posting) {
        return retrieve(posting, false);
    }

    private Posting retrieve(URI posting, boolean intake) {
        if (!supports(posting)) {
            throw new BusinessValidationException("Unsupported official Ashby posting identity");
        }
        String[] path = posting.getPath().split("/");
        URI source =
                URI.create(
                        "https://api.ashbyhq.com/posting-api/job-board/"
                                + path[1]
                                + (intake ? "?includeCompensation=true" : ""));
        String expected = "https://jobs.ashbyhq.com/" + path[1] + "/" + path[2];
        try {
            var jobs =
                    json.readTree(intake ? publicHttp.get(source) : fetch.get(source)).path("jobs");
            List<Posting> matches = new ArrayList<>();
            for (var job : jobs) {
                String url = job.path("jobUrl").asText("").replaceAll("/$", "");
                if (!expected.equals(url)) {
                    continue;
                }
                String text = job.path("descriptionPlain").asText("").trim();
                if (text.length() < 100 || text.length() > 200000) {
                    throw new BusinessValidationException(
                            "Official job description is empty or outside supported bounds");
                }
                String title = job.path("title").asText("");
                if (!intake) {
                    matches.add(new Posting(source.toString(), url, title, text));
                    continue;
                }
                String company = null;
                try {
                    String html = publicHttp.get(URI.create(expected));
                    company = HostedJobPostingSource.employerTitle(html, title, " @ ", true);
                    if (company == null) {
                        company = HostedJobPostingSource.employerTitle(html, title, " at ", true);
                    }
                } catch (Exception unavailable) {
                    /* Employer display name remains unverified. */
                }
                var salaryParts = new ArrayList<tools.jackson.databind.JsonNode>();
                for (var part : job.path("compensation").path("summaryComponents")) {
                    if ("Salary".equals(part.path("compensationType").asText())) {
                        salaryParts.add(part);
                    }
                }
                var salary =
                        salaryParts.size() == 1 ? salaryParts.getFirst() : json.createObjectNode();
                String summary =
                        job.path("compensation").path("compensationTierSummary").asText("");
                if (!summary.isBlank()) {
                    text += "\nCompensation\n" + summary;
                }
                var details =
                        new Details(
                                company,
                                "ASHBY",
                                path[2],
                                expected + "/application",
                                HostedJobPostingSource.nullable(job.path("location")),
                                HostedJobPostingSource.arrangement(
                                        job.path("workplaceType").asText()),
                                HostedJobPostingSource.nullable(job.path("employmentType")),
                                HostedJobPostingSource.amount(salary, "minValue"),
                                HostedJobPostingSource.amount(salary, "maxValue"),
                                HostedJobPostingSource.currency(
                                        salary.path("currencyCode").asText()),
                                HostedJobPostingSource.nullable(salary.path("interval")),
                                HostedJobPostingSource.date(job.path("publishedAt").asText()));
                matches.add(new Posting(source.toString(), url, title, text, details));
            }
            if (intake && matches.isEmpty()) {
                throw new PublicPostingHttp.PostingUnavailable();
            }
            if (matches.size() != 1) {
                throw new BusinessValidationException(
                        "Exact official job posting is unavailable or ambiguous");
            }
            return matches.getFirst();
        } catch (PublicPostingHttp.PostingUnavailable absent) {
            throw absent;
        } catch (BusinessValidationException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new BusinessValidationException(
                    "Official job posting retrieval failed; no applicant information was sent");
        }
    }
}
