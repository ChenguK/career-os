package com.chengukargbo.careeros.generation;

import com.chengukargbo.careeros.applications.*;
import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
@Transactional
public class CompanySourceReferenceService {
    public record Item(String category, String title, String factualText) {}

    public record Capture(String sourceIdentity, List<Item> items) {}

    private final CompanySourceReferenceRepository refs;
    private final ApplicationRepository apps;

    public CompanySourceReferenceService(
            CompanySourceReferenceRepository refs, ApplicationRepository apps) {
        this.refs = refs;
        this.apps = apps;
    }

    public List<CompanySourceReference> capture(Long appId, Capture request) {
        var app = apps.findById(appId).orElseThrow(() -> invalid("Application not found"));
        URI source, approved;
        try {
            source = URI.create(request.sourceIdentity());
            approved = URI.create(app.getJobOpportunity().getApplicationUrl());
        } catch (Exception e) {
            throw invalid("Authoritative company source identity is invalid");
        }
        if (!"https".equals(source.getScheme()) || !host(source).equals(host(approved))) {
            throw invalid("Company source does not match the approved employer identity");
        }
        List<CompanySourceReference> saved = new ArrayList<>();
        for (Item item : request.items()) {
            String category = Objects.toString(item.category(), "").trim(),
                    title = Objects.toString(item.title(), "").trim(),
                    text = Objects.toString(item.factualText(), "").trim();
            if (!Set.of("COMPANY_PRINCIPLE", "COMPANY_FACT").contains(category)
                    || title.isBlank()
                    || text.isBlank()) {
                throw invalid("Company source reference is incomplete");
            }
            String fingerprint =
                    sha(request.sourceIdentity() + "\n" + category + "\n" + title + "\n" + text);
            if (!refs.existsByApplicationIdAndCategoryAndTitleAndSourceFingerprint(
                    appId, category, title, fingerprint)) {
                saved.add(
                        refs.save(
                                new CompanySourceReference(
                                        appId,
                                        category,
                                        title,
                                        text,
                                        request.sourceIdentity(),
                                        fingerprint)));
            }
        }
        return saved;
    }

    private static String host(URI value) {
        return Objects.toString(value.getHost(), "")
                .toLowerCase(Locale.ROOT)
                .replaceFirst("^www\\.", "");
    }

    private static String sha(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static BusinessValidationException invalid(String value) {
        return new BusinessValidationException(value);
    }
}
