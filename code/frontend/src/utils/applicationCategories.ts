export const procurementCategories = [
  "办公用品", "电脑及数码设备", "办公家具", "软件与云服务", "网络与通信设备",
  "生产设备与工具", "原材料与零部件", "实验仪器与耗材", "图书与资料",
  "印刷与宣传品", "劳保与安全用品", "清洁与日用品", "食品与茶饮",
  "车辆与出行服务", "维修与保养", "装修与工程", "物流与仓储",
  "会议与活动服务", "培训与咨询", "专业服务与外包", "综合采购", "其他",
];

export const expenseLabels = {
  TRANSPORT: "交通出行",
  ACCOMMODATION: "住宿",
  MEALS: "餐饮",
  PARKING_TOLLS: "停车与过路费",
  FUEL: "加油与充电",
  TRAVEL_ALLOWANCE: "差旅补贴",
  OFFICE: "办公用品",
  EQUIPMENT: "设备与配件",
  MATERIALS: "材料与耗材",
  SOFTWARE: "软件与云服务",
  COMMUNICATION: "通信与网络",
  SHIPPING: "快递与物流",
  PRINTING: "印刷与资料",
  TRAINING: "培训与考试",
  CONFERENCE: "会议与活动",
  ENTERTAINMENT: "业务招待",
  MARKETING: "市场推广",
  MAINTENANCE: "维修与保养",
  RENT: "场地与租赁",
  UTILITIES: "水电与物业",
  SERVICES: "咨询与专业服务",
  FEES: "手续费与行政收费",
  OTHER: "其他",
};

// V12 的采购单用说明首行保存可读的分类，复制草稿时一起保留。
const prefix = "采购类别：";

export function procurementRemarks(category: string, notes: string) {
  if (!category) return notes || null;
  const text = prefix + category + (notes ? "\n" + notes : "");
  if (text.length > 2000) {
    throw new Error("采购类别和附加说明合计不能超过 2000 字，请缩短附加说明。");
  }
  return text;
}

export function readProcurementRemarks(text: string) {
  const [first, ...rest] = text.split("\n");
  const category = first?.startsWith(prefix) ? first.slice(prefix.length) : "";
  return procurementCategories.includes(category)
    ? { category, notes: rest.join("\n") }
    : { category: "", notes: text };
}
