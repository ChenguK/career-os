package com.chengukargbo.careeros.humanreview;

import com.chengukargbo.careeros.common.exception.BusinessValidationException;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/user-owned-projects")
public class UserOwnedProjectController {
    public record Request(
            Long sourceApplicationId,
            Long sourceHumanProviderBoundaryId,
            String projectName,
            String projectUrl,
            String projectDescription) {}

    public record View(
            Long id,
            Long sourceApplicationId,
            Long sourceHumanProviderBoundaryId,
            String projectName,
            String projectUrl,
            String projectDescription,
            String provenance,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {}

    private final JdbcTemplate jdbc;

    UserOwnedProjectController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @Transactional(readOnly = true)
    List<View> list() {
        return jdbc.query(
                "select id,source_application_id,source_human_provider_boundary_id,project_name,project_url,project_description,provenance,created_at,updated_at from user_owned_projects order by updated_at desc,id desc",
                (rs, n) -> view(rs));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    View create(@RequestBody Request r) {
        if (r == null
                || blank(r.projectName())
                || tooLong(r.projectName(), 200)
                || tooLong(r.projectUrl(), 1000)) {
            throw new BusinessValidationException("A valid user-authored project name is required");
        }
        if (r.sourceHumanProviderBoundaryId() != null) {
            Integer n =
                    jdbc.queryForObject(
                            "select count(*) from human_provider_input_boundaries where id=? and (? is null or application_id=?)",
                            Integer.class,
                            r.sourceHumanProviderBoundaryId(),
                            r.sourceApplicationId(),
                            r.sourceApplicationId());
            if (n == null || n != 1) {
                throw new BusinessValidationException("Project source boundary does not match");
            }
        }
        Long id =
                jdbc.queryForObject(
                        "insert into user_owned_projects(source_application_id,source_human_provider_boundary_id,project_name,project_url,project_description,provenance) values (?,?,?,?,?,'USER_AUTHORED') returning id",
                        Long.class,
                        r.sourceApplicationId(),
                        r.sourceHumanProviderBoundaryId(),
                        r.projectName().trim(),
                        clean(r.projectUrl()),
                        clean(r.projectDescription()));
        return get(id);
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    View get(@PathVariable Long id) {
        return jdbc.query(
                "select id,source_application_id,source_human_provider_boundary_id,project_name,project_url,project_description,provenance,created_at,updated_at from user_owned_projects where id=?",
                rs -> {
                    if (!rs.next()) {
                        throw new BusinessValidationException("User-owned project not found");
                    }
                    return view(rs);
                },
                id);
    }

    private static View view(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new View(
                rs.getLong(1),
                (Long) rs.getObject(2),
                (Long) rs.getObject(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getString(7),
                rs.getObject(8, OffsetDateTime.class),
                rs.getObject(9, OffsetDateTime.class));
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean tooLong(String value, int max) {
        return value != null && value.length() > max;
    }

    private static String clean(String value) {
        return blank(value) ? null : value.trim();
    }
}
