<script setup lang="ts">
import { computed, onMounted, reactive, ref, shallowRef } from "vue";
import {
  ElButton,
  ElEmpty,
  ElInput,
  ElOption,
  ElPagination,
  ElSelect,
  ElTable,
  ElTableColumn,
  ElTag,
} from "element-plus";
import {
  listReviewGroups,
  listReviews,
  type IdentityReview,
  type IdentityReviewGroup,
} from "@/api/admin";
import { authState } from "@/api/auth";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";

const items = ref<IdentityReview[]>([]);
const groups = ref<IdentityReviewGroup[]>([]);
const total = shallowRef(0);
const busy = shallowRef(false);
const query = reactive({
  status: "PENDING",
  keyword: "",
  departmentId: undefined as number | undefined,
  page: 0,
  size: 20,
});
const statusLabel: Record<string, string> = {
  PENDING: "待审核",
  APPROVED: "已批准",
  REJECTED: "已拒绝",
};
const statusType = (status: string) =>
  status === "APPROVED"
    ? "success"
    : status === "REJECTED"
      ? "danger"
      : "warning";
const reviewerLevel = computed(() =>
  authState.user?.roleKeys.includes("ROOT_ADMIN")
    ? "ROOT"
    : authState.user?.roleKeys.includes("SYSTEM_ADMIN")
      ? "GLOBAL"
      : "DEPARTMENT",
);
const reviewerNote = computed(() =>
  reviewerLevel.value === "ROOT"
    ? "最高级审批账号仅处理总系统管理员申请，不参与普通部门身份审核。"
    : reviewerLevel.value === "GLOBAL"
      ? "总系统管理员可处理全部部门及部门系统管理员申请；总系统管理员申请由最高级账号处理。"
      : "部门系统管理员只能处理本人正式所属部门的普通身份申请。",
);
const totalPending = computed(() =>
  groups.value.reduce((sum, item) => sum + item.pendingCount, 0),
);

async function load() {
  busy.value = true;
  try {
    const result = await listReviews(query);
    items.value = result.items;
    total.value = result.total;
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  } finally {
    busy.value = false;
  }
}

function search() {
  query.page = 0;
  void load();
}
async function loadGroups() {
  try {
    groups.value = await listReviewGroups();
  } catch (cause) {
    await showActionFeedback(readableHttpError(cause), { type: "error" });
  }
}
function selectGroup(group: IdentityReviewGroup | null) {
  query.departmentId = group?.departmentId ?? undefined;
  search();
}
onMounted(() => {
  void Promise.all([load(), loadGroups()]);
});
</script>

<template>
  <section>
    <div class="page-heading">
      <div>
        <h1>身份审核</h1>
        <p class="heading-note">
          {{ reviewerNote }}批准后权限立即生效，并写入管理审计。
        </p>
      </div>
    </div>
    <div class="review-workspace">
      <aside class="review-scope-panel" aria-label="按部门查看待审核身份">
        <div class="scope-heading">
          <strong>审核范围</strong><span>按申请部门分类</span>
        </div>
        <div class="department-groups">
          <button
            type="button"
            :class="[
              'group-card',
              { active: query.departmentId === undefined },
            ]"
            :aria-pressed="query.departmentId === undefined"
            @click="selectGroup(null)"
          >
            <span>{{
              reviewerLevel === "ROOT" ? "总系统管理员申请" : "全部可审核申请"
            }}</span
            ><strong>{{ totalPending }}</strong>
          </button>
          <button
            v-for="group in groups"
            :key="group.departmentId ?? group.departmentName"
            type="button"
            :class="[
              'group-card',
              { active: query.departmentId === group.departmentId },
            ]"
            :aria-pressed="query.departmentId === group.departmentId"
            @click="selectGroup(group)"
          >
            <span
              >{{ group.departmentName
              }}{{ group.organizationWide ? " · 总管理员申请" : "" }}</span
            ><strong>{{ group.pendingCount }}</strong>
          </button>
        </div>
      </aside>
      <section class="review-results" aria-labelledby="review-results-heading">
        <div class="results-heading">
          <div>
            <h2 id="review-results-heading">身份申请</h2>
            <p>审核前请核对申请部门、目标身份和权限范围。</p>
          </div>
          <span>共 {{ total }} 条</span>
        </div>
        <div class="toolbar">
          <el-select
            v-model="query.status"
            aria-label="审核状态"
            @change="search"
          >
            <el-option label="待审核" value="PENDING" /><el-option
              label="已批准"
              value="APPROVED"
            /><el-option label="已拒绝" value="REJECTED" />
          </el-select>
          <el-input
            v-model="query.keyword"
            name="identity-review-search"
            autocomplete="off"
            placeholder="用户名、姓名或邮箱…"
            clearable
            @keyup.enter="search"
          />
          <el-button type="primary" @click="search">查询</el-button>
        </div>
        <div class="table-region">
          <el-table v-if="items.length || busy" :data="items" v-loading="busy">
            <el-table-column
              prop="user.username"
              label="用户名"
              min-width="150"
            />
            <el-table-column
              prop="user.fullName"
              label="姓名"
              min-width="110"
            />
            <el-table-column
              prop="requestedDepartment.name"
              label="申请部门"
              min-width="120"
            />
            <el-table-column label="申请身份" min-width="160">
              <template #default="scope"
                ><div class="role-cell">
                  <span>{{ scope.row.requestedRole.displayName }}</span>
                  <el-tag
                    v-if="scope.row.requestedRole.elevated"
                    size="small"
                    type="warning"
                    effect="plain"
                    >高权限</el-tag
                  >
                </div></template
              >
            </el-table-column>
            <el-table-column label="状态" width="100">
              <template #default="scope"
                ><el-tag :type="statusType(scope.row.status)">{{
                  statusLabel[scope.row.status] || scope.row.status
                }}</el-tag></template
              >
            </el-table-column>
            <el-table-column label="操作" width="100" fixed="right">
              <template #default="scope"
                ><router-link
                  class="table-action-link"
                  :to="{
                    name: 'admin-identity-review-detail',
                    params: { id: scope.row.id },
                  }"
                  >审核详情</router-link
                ></template
              >
            </el-table-column>
          </el-table>
          <el-empty v-else description="当前没有符合条件的身份申请" />
        </div>
        <el-pagination
          v-if="total > 0"
          layout="total, prev, pager, next"
          :total="total"
          :page-size="query.size"
          :current-page="query.page + 1"
          class="pager"
          @current-change="
            (page) => {
              query.page = page - 1;
              load();
            }
          "
        />
      </section>
    </div>
  </section>
</template>

<style scoped>
.heading-note {
  margin: 10px 0 0;
  color: var(--app-muted);
  line-height: 1.6;
}
.review-workspace {
  min-width: 0;
  display: grid;
  grid-template-columns: 220px minmax(0, 1fr);
  overflow: hidden;
  border: 1px solid var(--app-line);
  border-radius: 9px;
  background: #fff;
  box-shadow: 0 8px 26px rgba(44, 71, 69, 0.05);
}
.review-scope-panel {
  padding: 20px 12px;
  background: #f3f7f5;
  border-right: 1px solid var(--app-line);
}
.scope-heading {
  display: grid;
  gap: 4px;
  padding: 0 8px 15px;
  border-bottom: 1px solid var(--app-line);
}
.scope-heading strong {
  font-size: 15px;
}
.scope-heading span {
  color: var(--app-muted);
  font-size: 12px;
}
.department-groups {
  display: grid;
  gap: 4px;
  padding-top: 10px;
}
.group-card {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 44px;
  padding: 9px 10px;
  border: 0;
  border-radius: 6px;
  background: transparent;
  color: var(--app-ink-soft);
  text-align: left;
  cursor: pointer;
  transition:
    background-color 0.16s cubic-bezier(0.2, 0.8, 0.2, 1),
    color 0.16s cubic-bezier(0.2, 0.8, 0.2, 1);
}
.group-card:hover {
  background: #e7efec;
  color: var(--app-primary-strong);
}
.group-card:focus-visible {
  outline: 3px solid rgba(23, 107, 104, 0.25);
  outline-offset: 2px;
}
.group-card.active {
  background: #fff;
  color: var(--app-primary-strong);
  font-weight: 700;
  box-shadow: 0 4px 13px rgba(44, 71, 69, 0.07);
}
.group-card strong {
  min-width: 24px;
  padding: 2px 6px;
  border-radius: 10px;
  background: #e6ecea;
  color: var(--app-danger);
  font-size: 12px;
  text-align: center;
  font-variant-numeric: tabular-nums;
}
.group-card.active strong {
  background: #f7e9e6;
}
.review-results {
  min-width: 0;
  padding: 24px 26px 22px;
}
.results-heading {
  display: flex;
  align-items: start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 20px;
}
.results-heading h2 {
  margin: 0;
  font-size: 20px;
}
.results-heading p {
  margin: 6px 0 0;
  color: var(--app-muted);
  font-size: 13px;
}
.results-heading > span {
  color: var(--app-muted);
  font-size: 12px;
}
.toolbar {
  margin-bottom: 18px;
}
.toolbar .el-select {
  flex: 0 0 140px;
}
.toolbar .el-input {
  max-width: 360px;
}
.table-region {
  min-width: 0;
  overflow: hidden;
}
.role-cell {
  display: flex;
  align-items: center;
  gap: 8px;
}
.pager {
  margin-top: 18px;
  justify-content: flex-end;
}
@media (max-width: 900px) {
  .review-workspace {
    grid-template-columns: 1fr;
  }
  .review-scope-panel {
    border-right: 0;
    border-bottom: 1px solid var(--app-line);
  }
  .department-groups {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
  .scope-heading {
    border-bottom: 0;
    padding-bottom: 6px;
  }
}
@media (max-width: 640px) {
  .review-results {
    padding: 20px 16px;
  }
  .department-groups {
    grid-template-columns: 1fr 1fr;
  }
  .group-card {
    background: rgba(255, 255, 255, 0.6);
  }
  .results-heading {
    align-items: flex-start;
    flex-direction: column;
    gap: 6px;
  }
  .toolbar .el-input {
    max-width: none;
  }
}
@media (max-width: 430px) {
  .department-groups {
    grid-template-columns: 1fr;
  }
}
</style>
