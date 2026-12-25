package cn.openlims.platform.equipment.model;

public final class EquipmentEnums {
    private EquipmentEnums() { }

    public enum EquipmentCategory {
        DRONE("无人机平台"),
        INSTRUMENT("测试仪器"),
        WORKBENCH("实验台/电源"),
        SENSOR("传感器/相机"),
        FABRICATION("3D打印/加工"),
        GENERAL("通用设备");

        private final String label;
        EquipmentCategory(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum EquipmentStatus {
        AVAILABLE("在库可借"),
        BORROWED("借出中"),
        MAINTENANCE("维修中"),
        SCRAPPED("已报废");

        private final String label;
        EquipmentStatus(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum BorrowStatus {
        SUBMITTED("待审批"),
        APPROVED("已通过待领用"),
        BORROWED("已领用"),
        RETURNED("已归还"),
        REJECTED("已驳回"),
        CANCELLED("已撤回");

        private final String label;
        BorrowStatus(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum ReturnCondition {
        INTACT("完好归还"),
        ABNORMAL("异常需维修");

        private final String label;
        ReturnCondition(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum MaintenanceStatus {
        PENDING_REVIEW("待确认"),
        OPEN("待维修"),
        IN_PROGRESS("维修中"),
        RESOLVED("已修复待验收"),
        CLOSED("已验收关闭"),
        REJECTED("已驳回");

        private final String label;
        MaintenanceStatus(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum MaintenanceUrgency {
        LOW("低"),
        MEDIUM("中"),
        HIGH("高"),
        URGENT("紧急");

        private final String label;
        MaintenanceUrgency(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum StockLogType {
        INBOUND("入库"),
        OUTBOUND("出库"),
        MAINTENANCE_USE("维修领用"),
        ADJUSTMENT("盘点调整");

        private final String label;
        StockLogType(String label) { this.label = label; }
        public String label() { return label; }
    }
}
