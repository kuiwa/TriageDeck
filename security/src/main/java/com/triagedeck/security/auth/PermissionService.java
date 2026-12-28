package com.triagedeck.security.auth;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.casbin.jcasbin.main.Enforcer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

@Service
public class PermissionService {

    private static final Map<String, List<String>> ACTIONS = Map.ofEntries(
            Map.entry("alert", List.of("read", "ingest", "clear")),
            Map.entry("audit", List.of("read", "read_raw", "read_masked", "export")),
            Map.entry("casbin", List.of("reload")),
            Map.entry("ai", List.of("briefing", "query", "digest")),
            Map.entry("whoami", List.of("read")),
            Map.entry("_perm", List.of("check")),
            Map.entry("guestbook", List.of("read", "write")),
            Map.entry("weather", List.of("configure")),
            Map.entry("learn", List.of("read", "write", "curate", "configure")),
            Map.entry("retail", List.of("read", "write", "ingest", "fulfill", "store_operate", "configure")),
            Map.entry("invest", List.of("read", "write", "manage_users")));

    private final String policyDir;
    private volatile Enforcer enforcer;

    public PermissionService(@Value("${app.casbin.policy-dir:}") String policyDir) {
        this.policyDir = policyDir;
        try {
            this.enforcer = loadEnforcer();
        } catch (IOException exception) {
            throw new IllegalStateException("Casbin resources could not be loaded", exception);
        }
    }

    private Enforcer loadEnforcer() throws IOException {
        Path model = resolveResource("casbin/model.conf");
        Path policy = resolveResource("casbin/policy.csv");
        return new Enforcer(model.toString(), policy.toString());
    }

    private Path resolveResource(String name) throws IOException {
        if (policyDir != null && !policyDir.isBlank()) {
            Path external;
            try {
                external = Path.of(policyDir).resolve(Path.of(name).getFileName());
            } catch (InvalidPathException exception) {
                throw new IOException("Invalid Casbin policy directory", exception);
            }
            if (!Files.isRegularFile(external) || !Files.isReadable(external)) {
                throw new IOException("Casbin resource is not readable: " + external);
            }
            return external;
        }
        return copyClasspathResource(name);
    }

    public boolean isAllowed(Set<String> roles, String obj, String act) {
        if (!ACTIONS.containsKey(obj) || !ACTIONS.get(obj).contains(act)) {
            return false;
        }
        Enforcer currentEnforcer = enforcer;
        for (String role : roles) {
            if (currentEnforcer.enforce(role, obj, act)) {
                return true;
            }
        }
        return false;
    }

    public List<Permission> permissions(Set<String> roles) {
        List<Permission> permissions = new ArrayList<>();
        for (Map.Entry<String, List<String>> entry : ACTIONS.entrySet()) {
            for (String act : entry.getValue()) {
                if (isAllowed(roles, entry.getKey(), act)) {
                    permissions.add(new Permission(entry.getKey(), act));
                }
            }
        }
        return permissions;
    }

    public boolean isValidObjectAndAction(String obj, String act) {
        return ACTIONS.containsKey(obj) && ACTIONS.get(obj).contains(act);
    }

    /** 重新加载策略文件（外部路径直接加载，无需重启应用）。 */
    public synchronized void reload() throws IOException {
        this.enforcer = loadEnforcer();
    }

    /** 返回当前加载的策略行数，供 reload 接口回显。 */
    public int getPolicySize() {
        return enforcer.getPolicy().size();
    }

    private static Path copyClasspathResource(String path) throws IOException {
        ClassPathResource resource = new ClassPathResource(path);
        try (InputStream input = resource.getInputStream()) {
            Path target = Files.createTempFile("triagedeck-", "-" + Path.of(path).getFileName());
            Files.writeString(target, new String(input.readAllBytes(), StandardCharsets.UTF_8));
            target.toFile().deleteOnExit();
            return target;
        }
    }

    public record Permission(String obj, String act) {
    }
}
