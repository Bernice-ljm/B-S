import { ElMessageBox } from "element-plus";

type FeedbackType = "success" | "warning" | "error" | "info";

interface FeedbackOptions {
  title?: string;
  type?: FeedbackType;
}

const dialogOptions = {
  confirmButtonText: "确认",
  closeOnClickModal: false,
  closeOnPressEscape: false,
  showClose: false,
  center: true,
  customClass: "action-feedback-dialog",
} as const;

export async function showActionFeedback(
  message: string,
  options: FeedbackOptions = {},
): Promise<void> {
  if (!message.trim()) return;
  const type = options.type ?? "success";
  await ElMessageBox.alert(
    message,
    options.title ?? (type === "error" ? "操作未完成" : "操作结果"),
    {
      ...dialogOptions,
      type,
    },
  );
}

export async function confirmAction(
  message: string,
  title = "操作确认",
  type: FeedbackType = "warning",
): Promise<boolean> {
  try {
    await ElMessageBox.confirm(message, title, {
      ...dialogOptions,
      type,
      cancelButtonText: "取消",
      showCancelButton: true,
    });
    return true;
  } catch (reason) {
    if (reason === "cancel" || reason === "close") return false;
    throw reason;
  }
}

export async function requestActionReason(
  message: string,
  title: string,
): Promise<string | null> {
  try {
    const result = await ElMessageBox.prompt(message, title, {
      ...dialogOptions,
      cancelButtonText: "取消",
      showCancelButton: true,
      inputPlaceholder: "请输入具体原因…",
      inputType: "textarea",
      inputValidator: (value) => Boolean(value?.trim()) || "原因不能为空",
    });
    return result.value.trim();
  } catch (reason) {
    if (reason === "cancel" || reason === "close") return null;
    throw reason;
  }
}
