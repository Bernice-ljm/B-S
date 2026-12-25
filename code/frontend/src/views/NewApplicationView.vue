<script setup lang="ts">
import {
  ElAlert,
  ElButton,
  ElCard,
  ElDatePicker,
  ElForm,
  ElFormItem,
  ElInput,
} from "element-plus";
import { computed, onMounted, reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { applicationsApi } from "@/api/applications";
import { readableHttpError } from "@/api/http";
import { showActionFeedback } from "@/utils/actionFeedback";
import type {
  ApplicationDetails,
  PublishedTemplate,
  ReimbursementDraftRequest,
  ReimbursementSourceOption,
  TravelCompanionOption,
  TravelDraftRequest,
} from "@/api/types";
import type { AttachmentView } from "@/api/types";
import ApplicationTypeSelector, {
  type ApplicationKind,
} from "@/components/applications/ApplicationTypeSelector.vue";
import CustomApplicationFields from "@/components/applications/CustomApplicationFields.vue";
import ProcurementApplicationFields, {
  type ProcurementApplicationForm,
} from "@/components/applications/ProcurementApplicationFields.vue";
import TravelApplicationFields, {
  type TravelApplicationForm,
} from "@/components/applications/TravelApplicationFields.vue";
import ReimbursementApplicationFields, {
  type ReimbursementApplicationForm,
} from "@/components/applications/ReimbursementApplicationFields.vue";
import { useReceiptOcr } from "@/composables/useReceiptOcr";
import { procurementRemarks, readProcurementRemarks } from "@/utils/applicationCategories";

const route = useRoute();
const router = useRouter();
const busy = ref(false);
const loading = ref(false);
const loadError = ref("");
const kind = ref<ApplicationKind>("procurement");
const templates = ref<PublishedTemplate[]>([]);
const selectedTemplate = ref<number>();
const draftId = ref<number>();
const rowVersion = ref(0);
const serverTotalMinor = ref<number | null>(null);
const knownAttachments = ref<AttachmentView[]>([]);
const applicationAttachmentIds = ref<number[]>([]);
const {
  jobs: ocrJobs,
  reviews: ocrReview,
  recognize: recognizeReceipt,
  confirm: confirmReceiptOcr,
  reject: rejectReceiptOcr,
  view: viewReceipt,
} = useReceiptOcr(draftId);
const editing = computed(() => draftId.value != null);
const kindMeta = {
  procurement: {
    title: "采购申请",
    note: "填写采购原因、物品明细与供应商报价。",
  },
  travel: { title: "差旅申请", note: "填写行程安排、同行人员与费用预算。" },
  reimbursement: { title: "报销申请", note: "整理费用明细、票据和关联申请。" },
  custom: { title: "自定义流程", note: "选择管理员发布的业务模板后填写。" },
} as const;
const selectedKindMeta = computed(() => kindMeta[kind.value]);

const form = reactive<ProcurementApplicationForm>({
  category: "",
  title: "",
  remarks: "",
  reason: "",
  expectedDate: "",
  budgetYuan: 0,
  singleSource: false,
  singleSourceReason: "",
  items: [newItem(), newItem()],
  quotes: [newQuote(true), newQuote(false)],
});
const travel = reactive<TravelApplicationForm>({
  purpose: "",
  origin: "",
  destination: "",
  startAt: "",
  endAt: "",
  budgetYuan: 0,
  transportMode: "",
  transportModeNote: "",
  companions: [],
});
const companionOptions = ref<TravelCompanionOption[]>([]);
const reimbursementSources = ref<ReimbursementSourceOption[]>([]);
const reimbursement = reactive<ReimbursementApplicationForm>({
  explanation: "",
  sourceApplicationId: null as number | null,
  overBudgetReason: "",
  expenses: [],
});
const customDate = ref("");
const titleDate = computed(() => {
  switch (kind.value) {
    case "procurement":
      return form.expectedDate;
    case "travel":
      return travel.startAt?.slice(0, 10);
    case "reimbursement":
      return reimbursement.expenses.map(item => item.incurredAt).filter(Boolean).sort()[0];
    case "custom":
      return customDate.value;
  }
});
const dateSource = computed(() => ({
  procurement: "期望日期",
  travel: "出发时间",
  reimbursement: "最早费用日期",
  custom: "事项日期",
})[kind.value]);

const titlePrefix = /^【([0-9]{4}-[0-9]{2}-[0-9]{2})】/;
const subjectLimit = 200 - "【YYYY-MM-DD】".length;

function applicationTitle() {
  const subject = form.title.trim().replace(titlePrefix, "").trim();
  if (!subject) throw new Error("请填写申请事项。");
  if (!titleDate.value) throw new Error(`请先填写${dateSource.value}，标题会自动带上日期。`);
  if (subject.length > subjectLimit) throw new Error(`申请事项最多填写 ${subjectLimit} 个字符。`);
  return `【${titleDate.value}】${subject}`;
}

const customValues = reactive<Record<number, string>>({});
const customAttachmentIds = reactive<Record<number, number[]>>({});
const minor = (value: number) => {
  const result = Math.round(value * 100);
  if (!Number.isFinite(value) || !Number.isSafeInteger(result) || result < 0) {
    throw new Error("金额超出支持范围");
  }
  return result;
};
function newItem() {
  return {
    itemName: "",
    specification: "",
    quantity: 1,
    unit: "件",
    unitPriceYuan: 0,
  };
}
function newQuote(selected = false) {
  return {
    supplierName: "",
    quoteTotalYuan: 0,
    quotedAt: "",
    selected,
    selectionReason: "",
    purchaseUrl: "",
    attachmentIds: [] as number[],
  };
}
function procurementBody() {
  return {
    title: applicationTitle(),
    remarks: procurementRemarks(form.category, form.remarks),
    reason: form.reason,
    expectedDate: form.expectedDate,
    budgetMinor: minor(form.budgetYuan),
    singleSource: form.singleSource,
    singleSourceReason: form.singleSourceReason || null,
    attachmentIds: applicationAttachmentIds.value,
    items: form.items.map((item) => ({
      itemName: item.itemName,
      specification: item.specification || null,
      quantity: item.quantity,
      unit: item.unit,
      unitPriceMinor: minor(item.unitPriceYuan),
    })),
    quotes: form.quotes.map((quote) => ({
      supplierName: quote.supplierName,
      quoteTotalMinor: minor(quote.quoteTotalYuan),
      quotedAt: quote.quotedAt,
      selected: quote.selected,
      selectionReason: quote.selectionReason || null,
      purchaseUrl: quote.purchaseUrl || null,
      attachmentIds: quote.attachmentIds,
    })),
  };
}

function customBody() {
  const template = templates.value.find(
    (item) => item.templateVersionId === selectedTemplate.value,
  );
  if (!template) throw new Error("请选择已发布模板");
  return {
    title: applicationTitle(),
    remarks: form.remarks || null,
    templateVersionId: template.templateVersionId,
    totalAmountMinor: 0,
    fields: template.fields.map((field) => ({
      fieldId: field.id,
      value:
        field.dataType === "ATTACHMENT" ? null : customValues[field.id] || null,
      attachmentIds:
        field.dataType === "ATTACHMENT"
          ? customAttachmentIds[field.id] || []
          : null,
    })),
  };
}

function travelBody(): TravelDraftRequest {
  if (!travel.startAt || !travel.endAt) throw new Error("请选择出发和返程时间");
  return {
    title: applicationTitle(),
    remarks: form.remarks || null,
    purpose: travel.purpose,
    origin: travel.origin,
    destination: travel.destination,
    startAt: travel.startAt,
    endAt: travel.endAt,
    budgetMinor: minor(travel.budgetYuan),
    transportMode: travel.transportMode || null,
    transportModeNote:
      travel.transportMode === "OTHER"
        ? travel.transportModeNote || null
        : null,
    companions: travel.companions.map((companion) => ({
      companionType: companion.companionType,
      companionUserId:
        companion.companionType === "SYSTEM_USER"
          ? companion.companionUserId || null
          : null,
      companionName:
        companion.companionType === "TEXT"
          ? companion.companionName || null
          : null,
    })),
    attachmentIds: applicationAttachmentIds.value,
  };
}

function reimbursementBody(): ReimbursementDraftRequest {
  return {
    title: applicationTitle(),
    remarks: form.remarks || null,
    explanation: reimbursement.explanation,
    sourceApplicationId: reimbursement.sourceApplicationId,
    overBudgetReason: reimbursement.overBudgetReason || null,
    expenseItems: reimbursement.expenses.map((expense) => ({
      expenseType: expense.expenseType,
      incurredAt: expense.incurredAt,
      amount: Number(expense.amountYuan).toFixed(2),
      purpose: expense.purpose,
      noReceiptException: expense.noReceiptException,
      exceptionReason: expense.noReceiptException
        ? expense.exceptionReason || null
        : null,
      receipts: expense.noReceiptException
        ? []
        : expense.receipts.map((attachmentId) => ({
            attachmentId,
            receiptNo: expense.receiptNumbers[attachmentId] || null,
          })),
    })),
  };
}

async function searchCompanions(keyword = "") {
  companionOptions.value = await applicationsApi.travelCompanionOptions(
    keyword.trim() || undefined,
  );
}

async function persistDraft() {
  if (kind.value === "procurement") {
    return editing.value
      ? applicationsApi.updateProcurement(
          draftId.value as number,
          rowVersion.value,
          procurementBody(),
        )
      : applicationsApi.createProcurement(procurementBody());
  }
  if (kind.value === "travel") {
    return editing.value
      ? applicationsApi.updateTravel(
          draftId.value as number,
          rowVersion.value,
          travelBody(),
        )
      : applicationsApi.createTravel(travelBody());
  }
  if (kind.value === "reimbursement") {
    const body = reimbursementBody();
    return editing.value
      ? applicationsApi.updateReimbursement(
          draftId.value as number,
          rowVersion.value,
          body,
        )
      : applicationsApi.createReimbursement(body);
  }
  return editing.value
    ? applicationsApi.updateCustom(
        draftId.value as number,
        rowVersion.value,
        customBody(),
      )
    : applicationsApi.createCustom(customBody());
}

async function save(submit: boolean) {
  if (busy.value) return;
  busy.value = true;
  try {
    const saved = await persistDraft();
    draftId.value = saved.id;
    rowVersion.value = saved.rowVersion;
    serverTotalMinor.value = saved.totalAmountMinor;
    if (submit) {
      await applicationsApi.submit(saved.id, saved.rowVersion);
      await showActionFeedback("申请已提交审批。确认后进入申请详情。");
      await router.push(`/applications/${saved.id}`);
    } else {
      await showActionFeedback("草稿已保存，金额已由服务端重新计算。");
      await router.replace({
        name: "new-application",
        query: { edit: saved.id },
      });
    }
  } catch (e) {
    const message = readableHttpError(e);
    await showActionFeedback(
      message === "请求失败" && e instanceof Error ? e.message : message,
      { type: "error" },
    );
  } finally {
    busy.value = false;
  }
}

function fill(details: ApplicationDetails) {
  if (details.status !== "DRAFT") throw new Error("该申请已不是草稿，不能编辑");
  if (
    !["PROCUREMENT", "TRAVEL", "REIMBURSEMENT", "CUSTOM"].includes(
      details.applicationType,
    )
  ) {
    throw new Error("当前表单暂不支持该申请类型");
  }
  draftId.value = details.id;
  rowVersion.value = details.rowVersion;
  serverTotalMinor.value = details.totalAmountMinor;
  knownAttachments.value = [...details.attachments];
  applicationAttachmentIds.value = details.attachments
    .filter(
      (attachment) =>
        attachment.purpose === "APPLICATION" || attachment.purpose === "OTHER",
    )
    .map((attachment) => attachment.id);
  form.title = details.title.replace(titlePrefix, "").trim();
  customDate.value = details.title.match(titlePrefix)?.[1] ?? "";
  form.remarks = details.remarks || "";
  kind.value =
    details.applicationType === "PROCUREMENT"
      ? "procurement"
      : details.applicationType === "TRAVEL"
        ? "travel"
        : details.applicationType === "REIMBURSEMENT"
          ? "reimbursement"
          : "custom";
  if (details.procurement) {
    const { category, notes } = readProcurementRemarks(form.remarks);
    form.category = category;
    form.remarks = notes;
    form.reason = details.procurement.reason;
    form.expectedDate = details.procurement.expectedDate;
    form.budgetYuan = details.procurement.budgetMinor / 100;
    form.singleSource = Boolean(details.procurement.singleSource);
    form.singleSourceReason = details.procurement.singleSourceReason || "";
    form.items.splice(
      0,
      form.items.length,
      ...details.procurement.items.map((item) => ({
        itemName: item.itemName,
        specification: item.specification || "",
        quantity: Number(item.quantity),
        unit: item.unit,
        unitPriceYuan: item.unitPriceMinor / 100,
      })),
    );
    form.quotes.splice(
      0,
      form.quotes.length,
      ...details.procurement.quotes.map((quote) => ({
        supplierName: quote.supplierName,
        quoteTotalYuan: quote.quoteTotalMinor / 100,
        quotedAt: quote.quotedAt,
        selected: quote.selected,
        selectionReason: quote.selectionReason || "",
        purchaseUrl: quote.purchaseUrl || "",
        attachmentIds: details.attachments
          .filter((attachment) => attachment.quoteId === quote.id)
          .map((attachment) => attachment.id),
      })),
    );
  } else if (details.travel) {
    travel.purpose = details.travel.purpose;
    travel.origin = details.travel.origin;
    travel.destination = details.travel.destination;
    travel.startAt = details.travel.startAt;
    travel.endAt = details.travel.endAt;
    travel.budgetYuan = details.travel.budgetMinor / 100;
    travel.transportMode = details.travel.transportMode || "";
    travel.transportModeNote = details.travel.transportModeNote || "";
    travel.companions.splice(
      0,
      travel.companions.length,
      ...details.travel.companions.map((companion) => ({
        companionType: companion.companionType,
        companionUserId: companion.companionUserId || undefined,
        companionName: companion.companionName,
      })),
    );
    details.travel.companions
      .filter((companion) => companion.companionUserId != null)
      .forEach((companion) => {
        if (
          !companionOptions.value.some(
            (option) => option.id === companion.companionUserId,
          )
        ) {
          companionOptions.value.push({
            id: companion.companionUserId as number,
            username: `user-${companion.companionUserId}`,
            fullName: companion.companionName,
          });
        }
      });
  } else if (details.reimbursement) {
    reimbursement.explanation = details.reimbursement.explanation;
    reimbursement.sourceApplicationId =
      details.reimbursement.sourceApplicationId;
    reimbursement.overBudgetReason =
      details.reimbursement.overBudgetReason || "";
    reimbursement.expenses.splice(
      0,
      reimbursement.expenses.length,
      ...details.reimbursement.expenseItems.map((item) => ({
        expenseType: item.expenseType,
        incurredAt: item.incurredAt,
        amountYuan: item.amountMinor / 100,
        purpose: item.purpose,
        noReceiptException: item.noReceiptException,
        exceptionReason: item.exceptionReason || "",
        receipts: item.receipts.map((receipt) => receipt.attachmentId),
        receiptNumbers: Object.fromEntries(
          item.receipts.map((receipt) => [
            receipt.attachmentId,
            receipt.receiptNo || "",
          ]),
        ),
      })),
    );
  } else {
    selectedTemplate.value = details.templateVersionId || undefined;
    const template = templates.value.find(
      (item) => item.templateVersionId === selectedTemplate.value,
    );
    template?.fields.forEach((field) => {
      customValues[field.id] = details.customFields[field.label] || "";
      customAttachmentIds[field.id] = details.attachments
        .filter((attachment) => attachment.fieldId === field.id)
        .map((attachment) => attachment.id);
    });
  }
}

onMounted(async () => {
  loading.value = true;
  try {
    const requestedType = String(route.query.type || "");
    if (requestedType in kindMeta)
      kind.value = requestedType as keyof typeof kindMeta;
    const [loadedTemplates, loadedSources] = await Promise.all([
      applicationsApi.templates(),
      applicationsApi.reimbursementSources(),
    ]);
    templates.value = loadedTemplates;
    reimbursementSources.value = loadedSources;
    await searchCompanions();
    const edit = Number(route.query.edit);
    if (Number.isSafeInteger(edit) && edit > 0)
      fill(await applicationsApi.details(edit));
  } catch (e) {
    loadError.value =
      e instanceof Error && readableHttpError(e) === "请求失败"
        ? e.message
        : readableHttpError(e);
  } finally {
    loading.value = false;
  }
});

function rememberAttachment(file: AttachmentView) {
  if (!knownAttachments.value.some((item) => item.id === file.id))
    knownAttachments.value.push(file);
}
</script>

<template>
  <section>
    <div class="page-heading">
      <div>
        <h1>{{ editing ? "编辑草稿" : "新建申请" }}</h1>
      </div>
    </div>
    <el-alert v-if="loadError" :title="loadError" type="error" show-icon />
    <div v-else class="application-builder">
      <ApplicationTypeSelector v-model="kind" :disabled="editing" />
      <el-card v-loading="loading" class="application-form-card">
        <div class="application-form-heading">
          <div>
            <h2>{{ selectedKindMeta.title }}</h2>
            <p>{{ selectedKindMeta.note }}</p>
          </div>
          <span>{{ editing ? "编辑草稿" : "新申请" }}</span>
        </div>
        <el-form label-position="top" class="form-grid floating-form">
          <el-form-item label="申请标题" :class="{ 'span-2': kind !== 'custom' }">
            <el-input
              v-model="form.title"
              :maxlength="subjectLimit"
              placeholder="填写申请事项"
              show-word-limit
            >
              <template #prefix>
                <span class="title-date" :class="{ pending: !titleDate }" :title="dateSource">
                  {{ titleDate ? `【${titleDate}】` : dateSource }}
                </span>
              </template>
            </el-input>
          </el-form-item>
          <el-form-item v-if="kind === 'custom'" label="事项日期" class="floating-field" required>
            <el-date-picker
              v-model="customDate"
              type="date"
              value-format="YYYY-MM-DD"
              placeholder="选择事项日期"
            />
          </el-form-item>
          <el-form-item label="附加说明" class="span-2"
            ><el-input v-model="form.remarks" type="textarea" maxlength="2000"
          /></el-form-item>
          <ProcurementApplicationFields
            v-if="kind === 'procurement'"
            v-model="form"
            v-model:attachment-ids="applicationAttachmentIds"
            :server-total-minor="serverTotalMinor"
            :files="knownAttachments"
            @uploaded="rememberAttachment"
          />
          <TravelApplicationFields
            v-else-if="kind === 'travel'"
            v-model="travel"
            v-model:attachment-ids="applicationAttachmentIds"
            :server-total-minor="serverTotalMinor"
            :files="knownAttachments"
            :companion-options="companionOptions"
            @search-companions="searchCompanions"
            @uploaded="rememberAttachment"
          />
          <ReimbursementApplicationFields
            v-else-if="kind === 'reimbursement'"
            v-model="reimbursement"
            :sources="reimbursementSources"
            :files="knownAttachments"
            :jobs="ocrJobs"
            :reviews="ocrReview"
            :draft-saved="editing"
            @uploaded="rememberAttachment"
            @recognize="recognizeReceipt"
            @confirm-ocr="confirmReceiptOcr"
            @reject-ocr="rejectReceiptOcr"
            @view-receipt="viewReceipt"
          />
          <CustomApplicationFields
            v-else
            v-model:selected-template="selectedTemplate"
            v-model:values="customValues"
            v-model:attachment-ids="customAttachmentIds"
            :templates="templates"
            :files="knownAttachments"
            :editing="editing"
            @uploaded="rememberAttachment"
          />
          <div class="span-2 actions">
            <el-button :loading="busy" @click="save(false)">保存草稿</el-button>
            <el-button type="primary" :loading="busy" @click="save(true)"
              >保存并提交</el-button
            >
          </div>
        </el-form>
      </el-card>
    </div>
  </section>
</template>

<style scoped>
.title-date {
  color: var(--app-primary-strong);
  white-space: nowrap;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.title-date.pending {
  color: var(--app-muted);
  border-right: 1px solid var(--app-line);
  padding-right: 10px;
}
.application-builder {
  display: grid;
  grid-template-columns: 252px minmax(0, 1fr);
  gap: 22px;
  align-items: start;
}
.application-form-card {
  min-width: 0;
  border-radius: 8px;
  border-color: var(--app-line);
}
.application-form-card :deep(.el-card__body) {
  padding: 28px 30px 30px;
}
.application-form-heading {
  display: flex;
  align-items: start;
  justify-content: space-between;
  gap: 20px;
  padding-bottom: 20px;
  border-bottom: 1px solid var(--app-line);
}
.application-form-heading h2 {
  margin: 0;
  font-size: 21px;
}
.application-form-heading p {
  margin: 7px 0 0;
  color: var(--app-muted);
  font-size: 13px;
}
.application-form-heading > span {
  padding: 5px 9px;
  border-radius: 4px;
  background: #edf3f1;
  color: var(--app-primary-strong);
  font-size: 12px;
  font-weight: 700;
}
.form-grid :deep(.el-input-number),
.form-grid :deep(.el-date-editor),
.form-grid :deep(.el-select) {
  width: 100%;
}
@media (max-width: 960px) {
  .application-builder {
    grid-template-columns: 1fr;
  }
}
@media (max-width: 720px) {
  .application-form-card :deep(.el-card__body) {
    padding: 20px 16px;
  }
}
</style>
