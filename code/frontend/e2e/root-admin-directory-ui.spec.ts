import { expect, test, type Route } from "@playwright/test";

const rootUser = {
  userId: 8,
  username: "root.approver",
  fullName: "最高级管理员审批账号",
  email: "root.approver@example.test",
  status: "ACTIVE",
  department: { id: 1, departmentCode: "R_AND_D", name: "研发部" },
  roleKeys: ["EMPLOYEE", "ROOT_ADMIN"],
  membershipRequest: null,
  avatarVersion: null,
};

function json(route: Route, body: unknown, status = 200) {
  return route.fulfill({
    status,
    contentType: "application/json",
    body: JSON.stringify(body),
  });
}

test("root administrator loads user and department management without template authorization", async ({
  page,
}) => {
  const paths: string[] = [];
  await page.route(/^https?:\/\/[^/]+\/api\//, async (route) => {
    const path = new URL(route.request().url()).pathname;
    paths.push(path);
    if (path === "/api/auth/me") return json(route, rootUser);
    if (path === "/api/notifications/unread-count") return json(route, { count: 0 });
    if (path === "/api/workflow/tasks/pending") {
      return json(route, { items: [], total: 0, page: 0, size: 1 });
    }
    if (path === "/api/admin/departments/options") {
      return json(route, [
        { id: 1, departmentCode: "R_AND_D", name: "研发部", status: "ACTIVE" },
      ]);
    }
    if (path === "/api/admin/roles") {
      return json(route, [
        { roleKey: "SYSTEM_ADMIN", displayName: "总系统管理员", status: "ACTIVE" },
      ]);
    }
    if (path === "/api/admin/identity-reviews") {
      return json(route, { items: [], total: 0, page: 0, size: 1 });
    }
    if (path === "/api/admin/users" || path === "/api/admin/departments") {
      return json(route, { items: [], total: 0, page: 0, size: 20 });
    }
    return json(route, { items: [], total: 0, page: 0, size: 20 });
  });

  await page.goto("/admin/users");
  await expect(page.getByRole("heading", { name: "用户管理" })).toBeVisible();
  await expect(page.getByRole("dialog")).toHaveCount(0);

  await page.goto("/admin/departments");
  await expect(page.getByRole("heading", { name: "部门管理" })).toBeVisible();
  await expect(page.getByRole("dialog")).toHaveCount(0);

  expect(paths).toContain("/api/admin/departments/options");
  expect(paths).not.toContain("/api/admin/workflow-template-options/departments");
});
