package edu.zju.approval.auth;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class RegistrationRolePolicy {
    private static final String PREFIX = "@registration-role=";
    private static final Map<String, RegistrationRoleOption> OPTIONS = buildOptions();

    private RegistrationRolePolicy() { }

    public static List<RegistrationRoleOption> options() {
        return List.copyOf(OPTIONS.values());
    }

    public static RegistrationRoleOption option(String value) {
        RegistrationRoleOption result = OPTIONS.get(normalize(value));
        if (result == null) throw new IllegalArgumentException("Requested role is unavailable");
        return result;
    }

    public static String normalize(String value) {
        return value == null || value.isBlank() ? "EMPLOYEE" : value.trim().toUpperCase(Locale.ROOT);
    }

    public static String pendingReason(String roleKey) {
        return PREFIX + option(roleKey).roleKey();
    }

    public static String reviewedReason(String roleKey, String reviewReason) {
        String metadata = pendingReason(roleKey);
        if (reviewReason == null || reviewReason.isBlank()) return metadata;
        String note = reviewReason.trim();
        if (metadata.length() + 1 + note.length() > 500) {
            throw new IllegalArgumentException("Review reason is too long");
        }
        return metadata + "\n" + note;
    }

    public static String requestedRoleKey(String storedReason) {
        if (storedReason == null || !storedReason.startsWith(PREFIX)) return "EMPLOYEE";
        int end = storedReason.indexOf('\n');
        String value = storedReason.substring(PREFIX.length(), end < 0 ? storedReason.length() : end);
        return option(value).roleKey();
    }

    public static String reviewReason(String storedReason) {
        if (storedReason == null || storedReason.isBlank()) return null;
        if (!storedReason.startsWith(PREFIX)) return storedReason;
        int separator = storedReason.indexOf('\n');
        return separator < 0 || separator == storedReason.length() - 1
                ? null : storedReason.substring(separator + 1);
    }

    private static Map<String, RegistrationRoleOption> buildOptions() {
        Map<String, RegistrationRoleOption> result = new LinkedHashMap<>();
        add(result, "EMPLOYEE", "普通员工", "创建申请并查看与本人相关的审批进度。",
                List.of("创建和管理本人申请", "查看本人通知与个人统计"), false);
        add(result, "DEPARTMENT_MANAGER", "部门负责人", "申请部门管理身份；具体审批任务仍由部门岗位和流程配置决定。",
                List.of("普通员工权限", "处理分配给本人的部门审批", "查看本部门统计"), true);
        add(result, "FINANCE_APPROVER", "财务审批人", "申请财务审批身份；只有被流程实际指定后才会收到待办。",
                List.of("普通员工权限", "处理分配给本人的财务审批任务"), true);
        add(result, "ENTERPRISE_APPROVER", "企业审批人", "申请企业级审批身份；只有被流程实际指定后才会收到待办。",
                List.of("普通员工权限", "处理分配给本人的企业审批任务"), true);
        add(result, "DEPARTMENT_ADMIN", "部门系统管理员", "管理申请人所属部门的普通身份审核；部门边界由服务端强制限制。",
                List.of("普通员工权限", "审核本部门普通身份申请", "不能审核部门管理员、总系统管理员或其他部门申请"), true);
        add(result, "SYSTEM_ADMIN", "总系统管理员", "组织级高权限身份，可管理全组织账号、部门、流程与系统配置。",
                List.of("普通员工权限", "审核全部部门及部门系统管理员", "管理部门、流程模板和系统配置", "查看管理审计与全局统计"), true);
        return java.util.Collections.unmodifiableMap(result);
    }

    private static void add(Map<String, RegistrationRoleOption> target, String key, String name,
                            String description, List<String> permissions, boolean elevated) {
        target.put(key, new RegistrationRoleOption(key, name, description, permissions, elevated));
    }
}
