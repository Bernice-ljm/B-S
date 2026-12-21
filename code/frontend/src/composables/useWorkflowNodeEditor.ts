import { computed, type Ref } from "vue";
import {
  blankWorkflowNode,
  moveWorkflowNode,
  type WorkflowNodeEditorModel,
} from "@/components/workflow/workflowVisualization";

export function useWorkflowNodeEditor(
  nodes: Ref<WorkflowNodeEditorModel[]>,
  selectedKey: Ref<string | null>,
) {
  const selectedIndex = computed(() =>
    nodes.value.findIndex((node) => node.clientKey === selectedKey.value),
  );
  const selectedNode = computed(() =>
    selectedIndex.value >= 0 ? nodes.value[selectedIndex.value] : null,
  );

  function select(clientKey: string) {
    selectedKey.value = clientKey;
  }

  function add() {
    const node = blankWorkflowNode();
    nodes.value.push(node);
    selectedKey.value = node.clientKey;
  }

  function move(clientKey: string, offset: -1 | 1) {
    const index = nodes.value.findIndex((node) => node.clientKey === clientKey);
    moveWorkflowNode(nodes.value, index, offset);
  }

  function removeSelected() {
    const index = selectedIndex.value;
    if (index < 0) return;
    nodes.value.splice(index, 1);
    selectedKey.value =
      nodes.value[Math.min(index, nodes.value.length - 1)]?.clientKey ?? null;
  }

  function changeApprovalMode(mode: string) {
    if (!selectedNode.value) return;
    selectedNode.value.approvalMode = mode;
    selectedNode.value.ruleType =
      mode === "SINGLE" ? "APPLICANT_DEPARTMENT_DUTY" : "DIRECT_USERS";
  }

  return {
    selectedIndex,
    selectedNode,
    select,
    add,
    move,
    removeSelected,
    changeApprovalMode,
  };
}
