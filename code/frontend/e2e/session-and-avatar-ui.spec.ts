import { expect, test, type Page, type Route } from "@playwright/test";

const user = {
  userId: 31,
  username: "profile.user",
  fullName: "资料用户",
  email: "profile@example.test",
  status: "ACTIVE",
  department: { id: 2, departmentCode: "SEC", name: "安全部" },
  roleKeys: ["EMPLOYEE"],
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

test("logout ignores an authentication failure from an earlier polling request", async ({ page }) => {
  let pendingPoll: Route | null = null;
  let pollStarted!: () => void;
  const pollReady = new Promise<void>((resolve) => {
    pollStarted = resolve;
  });

  await page.route(/^https?:\/\/[^/]+\/api\//, async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/auth/me") return json(route, user);
    if (path === "/api/auth/csrf") {
      return json(route, { headerName: "X-XSRF-TOKEN", token: "test-token" });
    }
    if (path === "/api/auth/logout") return route.fulfill({ status: 204 });
    if (path === "/api/notifications/unread-count") {
      pendingPoll = route;
      pollStarted();
      return;
    }
    if (path === "/api/workflow/tasks/pending") {
      return json(route, { items: [], total: 0, page: 0, size: 1 });
    }
    return json(route, { items: [], total: 0, page: 0, size: 20 });
  });

  await page.goto("/profile");
  await pollReady;
  await page.getByRole("button", { name: "退出登录" }).click();
  await expect(page).toHaveURL(/\/login$/);

  await pendingPoll!.fulfill({
    status: 401,
    contentType: "application/json",
    body: JSON.stringify({
      code: "AUTHENTICATION_REQUIRED",
      message: "Authentication required",
    }),
  });
  await page.waitForTimeout(100);

  await expect(page.getByRole("dialog")).toHaveCount(0);
  await expect(page.getByText("Authentication required")).toHaveCount(0);
});

test("logout ignores an authentication failure from a request started during session cleanup", async ({
  page,
}) => {
  let csrfRequest: Route | null = null;
  let csrfStarted!: () => void;
  const csrfReady = new Promise<void>((resolve) => {
    csrfStarted = resolve;
  });

  await page.route(/^https?:\/\/[^/]+\/api\//, async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/auth/me") return json(route, user);
    if (path === "/api/auth/csrf") {
      csrfRequest = route;
      csrfStarted();
      return;
    }
    if (path === "/api/auth/logout") return route.fulfill({ status: 204 });
    if (path === "/api/notifications/unread-count") return json(route, { count: 0 });
    if (path === "/api/workflow/tasks/pending") {
      return json(route, { items: [], total: 0, page: 0, size: 1 });
    }
    return json(route, { items: [], total: 0, page: 0, size: 20 });
  });

  await page.goto("/profile");
  const logoutClick = page.getByRole("button", { name: "退出登录" }).click();
  await csrfReady;
  await csrfRequest!.fulfill({
    status: 401,
    contentType: "application/json",
    body: JSON.stringify({
      code: "AUTHENTICATION_REQUIRED",
      message: "Authentication required",
    }),
  });
  await logoutClick;
  await expect(page).toHaveURL(/\/login$/);
  await expect(page.getByRole("dialog")).toHaveCount(0);
});

test("profile lets the signed-in user upload and remove an avatar", async ({ page }) => {
  let uploaded = false;
  let removed = false;
  await page.route(/^https?:\/\/[^/]+\/api\//, async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === "/api/auth/me" && route.request().method() === "GET") return json(route, user);
    if (path === "/api/auth/csrf") {
      return json(route, { headerName: "X-XSRF-TOKEN", token: "test-token" });
    }
    if (path === "/api/auth/me/avatar" && route.request().method() === "PUT") {
      uploaded = true;
      return json(route, { avatarVersion: 1001 });
    }
    if (path === "/api/auth/me/avatar" && route.request().method() === "DELETE") {
      removed = true;
      return route.fulfill({ status: 204 });
    }
    if (path === "/api/notifications/unread-count") return json(route, { count: 0 });
    if (path === "/api/workflow/tasks/pending") {
      return json(route, { items: [], total: 0, page: 0, size: 1 });
    }
    return json(route, {}, 404);
  });

  await page.goto("/profile");
  await page.getByLabel("选择新头像").setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.from("avatar-test"),
  });
  await expect(page.getByRole("dialog")).toContainText("头像已更新");
  await page.getByRole("dialog").getByRole("button", { name: "确认" }).click();
  expect(uploaded).toBe(true);

  await page.getByRole("button", { name: "恢复默认" }).click();
  await page
    .getByRole("dialog", { name: "恢复默认头像" })
    .getByRole("button", { name: "确认" })
    .click();
  const result = page.getByRole("dialog", { name: "操作结果" });
  await expect(result).toContainText("已恢复默认头像");
  await result.getByRole("button", { name: "确认" }).click();
  expect(removed).toBe(true);
});
