import { reactive } from "vue";
import { listReviews } from "./admin";
import { applicationsApi } from "./applications";

export const actionQueueState = reactive({
  pendingTasks: 0,
  pendingIdentityReviews: 0,
});

export async function refreshActionQueues(
  roleKeys: readonly string[],
): Promise<void> {
  const identityRequest = roleKeys.some((role) =>
    ["ROOT_ADMIN", "SYSTEM_ADMIN", "DEPARTMENT_ADMIN"].includes(role),
  )
    ? listReviews({ status: "PENDING", page: 0, size: 1 })
    : Promise.resolve(null);
  const [pending, identities] = await Promise.all([
    applicationsApi.pending(0, 1),
    identityRequest,
  ]);
  actionQueueState.pendingTasks = pending.total;
  actionQueueState.pendingIdentityReviews = identities?.total ?? 0;
}

export function clearActionQueues(): void {
  actionQueueState.pendingTasks = 0;
  actionQueueState.pendingIdentityReviews = 0;
}
