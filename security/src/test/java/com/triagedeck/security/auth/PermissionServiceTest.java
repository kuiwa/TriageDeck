package com.triagedeck.security.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PermissionServiceTest {

    private final PermissionService permissionService = new PermissionService("");

    @Test
    void should_allow_when_any_role_allows() {
        assertThat(permissionService.isAllowed(
                Set.of("viewer", "operator"), "alert", "clear")).isTrue();
    }

    @Test
    void should_deny_alert_clear_for_viewer() {
        assertThat(permissionService.isAllowed(
                Set.of("viewer"), "alert", "clear")).isFalse();
    }

    @Test
    void should_not_match_wildcard() {
        assertThat(permissionService.isAllowed(
                Set.of("operator"), "alert", "*")).isFalse();
    }

    @Test
    void should_allow_read_raw_for_admin() {
        assertThat(permissionService.isAllowed(
                Set.of("admin"), "audit", "read_raw")).isTrue();
    }

    @Test
    void should_deny_read_raw_for_operator() {
        assertThat(permissionService.isAllowed(
                Set.of("operator"), "audit", "read_raw")).isFalse();
    }

    @Test
    void should_deny_read_raw_for_viewer() {
        assertThat(permissionService.isAllowed(
                Set.of("viewer"), "audit", "read_raw")).isFalse();
    }

    @Test
    void should_allow_read_masked_for_operator() {
        assertThat(permissionService.isAllowed(
                Set.of("operator"), "audit", "read_masked")).isTrue();
    }

    @Test
    void should_allow_read_masked_for_viewer() {
        assertThat(permissionService.isAllowed(
                Set.of("viewer"), "audit", "read_masked")).isTrue();
    }

    @Test
    void should_deny_service_when_no_raw_or_masked_permission() {
        assertThat(permissionService.isAllowed(
                Set.of("service"), "audit", "read_raw")).isFalse();
        assertThat(permissionService.isAllowed(
                Set.of("service"), "audit", "read_masked")).isFalse();
    }

    @Test
    void should_allow_casbin_reload_only_for_admin() {
        assertThat(permissionService.isAllowed(Set.of("admin"), "casbin", "reload")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("operator"), "casbin", "reload")).isFalse();
    }

    @Test
    void should_allow_weather_configure_only_for_admin() {
        assertThat(permissionService.isAllowed(Set.of("admin"), "weather", "configure")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("operator"), "weather", "configure")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("viewer"), "weather", "configure")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("service"), "weather", "configure")).isFalse();
    }

    @Test
    void should_allow_learn_configure_only_for_admin() {
        assertThat(permissionService.isAllowed(Set.of("admin"), "learn", "configure")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("learner"), "learn", "configure")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("operator"), "learn", "configure")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("viewer"), "learn", "configure")).isFalse();
    }

    @Test
    void should_deny_other_domains_for_learner() {
        assertThat(permissionService.isAllowed(Set.of("learner"), "learn", "read")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("learner"), "learn", "write")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("learner"), "learn", "curate")).isFalse();

        assertThat(permissionService.isAllowed(Set.of("learner"), "alert", "read")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "alert", "clear")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "alert", "ingest")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "audit", "read")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "audit", "read_raw")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "audit", "read_masked")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "audit", "export")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "ai", "briefing")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "ai", "query")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "ai", "digest")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "guestbook", "read")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "guestbook", "write")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "weather", "configure")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "casbin", "reload")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "retail", "read")).isFalse();
    }

    @Test
    void should_allow_retail_roles_only_their_actions() {
        assertThat(permissionService.isAllowed(Set.of("retail-operator"), "retail", "read")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-operator"), "retail", "write")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-operator"), "retail", "ingest")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-operator"), "retail", "store_operate")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-operator"), "retail", "configure")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("retail-warehouse"), "retail", "read")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-warehouse"), "retail", "fulfill")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-warehouse"), "retail", "write")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("retail-dealer"), "retail", "read")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-dealer"), "retail", "store_operate")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("retail-dealer"), "retail", "fulfill")).isFalse();
    }

    @Test
    void should_deny_other_domains_for_retail_roles() {
        for (String role : Set.of("retail-operator", "retail-warehouse", "retail-dealer")) {
            assertThat(permissionService.isAllowed(Set.of(role), "alert", "read")).isFalse();
            assertThat(permissionService.isAllowed(Set.of(role), "audit", "read")).isFalse();
            assertThat(permissionService.isAllowed(Set.of(role), "ai", "query")).isFalse();
            assertThat(permissionService.isAllowed(Set.of(role), "learn", "read")).isFalse();
            assertThat(permissionService.isAllowed(Set.of(role), "guestbook", "read")).isFalse();
        }
    }

    @Test
    void should_deny_retail_for_learner() {
        assertThat(permissionService.isAllowed(Set.of("learner"), "retail", "read")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("learner"), "retail", "write")).isFalse();
    }

    @Test
    void should_reject_unknown_weather_action() {
        assertThat(permissionService.isAllowed(Set.of("admin"), "weather", "read")).isFalse();
        assertThat(permissionService.isValidObjectAndAction("weather", "configure")).isTrue();
    }

    @Test
    void should_allow_guestbook_read_only_for_admin() {
        assertThat(permissionService.isAllowed(Set.of("admin"), "guestbook", "read")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("operator"), "guestbook", "read")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("viewer"), "guestbook", "read")).isFalse();
        assertThat(permissionService.isAllowed(Set.of("service"), "guestbook", "read")).isFalse();
    }

    @Test
    void should_allow_guestbook_write_for_admin_operator_and_viewer() {
        assertThat(permissionService.isAllowed(Set.of("admin"), "guestbook", "write")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("operator"), "guestbook", "write")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("viewer"), "guestbook", "write")).isTrue();
        assertThat(permissionService.isAllowed(Set.of("service"), "guestbook", "write")).isFalse();
    }

    @Test
    void should_reload_policy_from_external_directory(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("model.conf"), modelConf());
        Path policy = tempDir.resolve("policy.csv");
        Files.writeString(policy, """
                p, admin, audit, read_raw
                p, viewer, audit, read_masked
                """);

        PermissionService external = new PermissionService(tempDir.toString());
        assertThat(external.isAllowed(Set.of("viewer"), "audit", "read_masked")).isTrue();

        Files.writeString(policy, "p, admin, audit, read_raw\n");
        external.reload();

        assertThat(external.isAllowed(Set.of("viewer"), "audit", "read_masked")).isFalse();
    }

    @Test
    void should_fail_when_external_policy_file_is_missing(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("model.conf"), modelConf());

        assertThatThrownBy(() -> new PermissionService(tempDir.toString()))
                .isInstanceOf(IllegalStateException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    private String modelConf() {
        return """
                [request_definition]
                r = sub, obj, act

                [policy_definition]
                p = sub, obj, act

                [policy_effect]
                e = some(where (p.eft == allow))

                [matchers]
                m = r.sub == p.sub && r.obj == p.obj && r.act == p.act
                """;
    }
}
