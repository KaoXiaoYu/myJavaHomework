package cn.openlims.platform.equipment.service;

import cn.openlims.platform.equipment.model.ConsumableEntity;
import cn.openlims.platform.equipment.model.ConsumableStockLogEntity;
import cn.openlims.platform.equipment.model.EquipmentBorrowEntity;
import cn.openlims.platform.equipment.model.EquipmentEntity;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentCategory;
import cn.openlims.platform.equipment.model.EquipmentEnums.EquipmentStatus;
import cn.openlims.platform.equipment.model.EquipmentEnums.MaintenanceUrgency;
import cn.openlims.platform.equipment.model.EquipmentEnums.StockLogType;
import cn.openlims.platform.equipment.model.MaintenanceTicketEntity;
import cn.openlims.platform.equipment.repository.ConsumableRepository;
import cn.openlims.platform.equipment.repository.ConsumableStockLogRepository;
import cn.openlims.platform.equipment.repository.EquipmentBorrowRepository;
import cn.openlims.platform.equipment.repository.EquipmentRepository;
import cn.openlims.platform.equipment.repository.MaintenanceTicketRepository;
import cn.openlims.platform.identity.model.AccountEntity;
import cn.openlims.platform.identity.repository.AccountRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Component
@Order(210)
public class EquipmentDataInitializer implements ApplicationRunner {

    private final EquipmentRepository equipments;
    private final ConsumableRepository consumables;
    private final ConsumableStockLogRepository stockLogs;
    private final EquipmentBorrowRepository borrows;
    private final MaintenanceTicketRepository tickets;
    private final AccountRepository accounts;

    public EquipmentDataInitializer(
            EquipmentRepository equipments,
            ConsumableRepository consumables,
            ConsumableStockLogRepository stockLogs,
            EquipmentBorrowRepository borrows,
            MaintenanceTicketRepository tickets,
            AccountRepository accounts
    ) {
        this.equipments = equipments;
        this.consumables = consumables;
        this.stockLogs = stockLogs;
        this.borrows = borrows;
        this.tickets = tickets;
        this.accounts = accounts;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (equipments.count() == 0) {
            seedEquipmentsAndFlows();
        }
        if (consumables.count() == 0) {
            seedConsumables();
        }
    }

    private void seedEquipmentsAndFlows() {
        LocalDate now = LocalDate.now();
        EquipmentEntity drone1 = equipments.save(new EquipmentEntity(
                "EQ-UAV-001", "四旋翼科研测试无人机 #1", "PX4-F450-Pro", EquipmentCategory.DRONE,
                "A区 102 飞行准备柜", "指导教师", now.minusMonths(10), now.plusMonths(14),
                "参见《多旋翼无人机起飞前检查与飞行安全规程》《飞控与电调常见异常代码及排查指南》",
                "轴距 450mm，Pixhawk 6C 飞控，4S 5200mAh 锂电池，配 RTK 模块"
        ));
        EquipmentEntity drone2 = equipments.save(new EquipmentEntity(
                "EQ-UAV-002", "集群编队微型无人机 #2", "Crazyflie-Lab2", EquipmentCategory.DRONE,
                "A区 102 飞行准备柜", "指导教师", now.minusMonths(8), now.plusMonths(16),
                "参见《多旋翼无人机起飞前检查与飞行安全规程》",
                "室内光流定位，支持 UWB 协同编队实验"
        ));
        EquipmentEntity scope = equipments.save(new EquipmentEntity(
                "EQ-INS-001", "四通道数字荧光示波器", "Rigol MSO5104", EquipmentCategory.INSTRUMENT,
                "B区 205 电子测试台 #1", "核心成员", now.minusMonths(14), now.plusMonths(22),
                "参见《数字示波器操作手册与探头校准指南》",
                "100MHz 带宽，8GSa/s 采样率，标配 4 支 10x 无源探头"
        ));
        EquipmentEntity psu = equipments.save(new EquipmentEntity(
                "EQ-PWR-001", "三路可编程直流稳压电源", "IT6322A", EquipmentCategory.WORKBENCH,
                "B区 205 电子测试台 #2", "核心成员", now.minusMonths(12), now.plusMonths(12),
                "参见《可编程直流稳压电源使用与过流保护说明》",
                "0-30V / 3A 双路 + 0-5V / 3A，支持 OCP/OVP 硬件过流保护"
        ));
        EquipmentEntity printer = equipments.save(new EquipmentEntity(
                "EQ-FAB-001", "高速 FDM 3D 打印机", "Bambu X1-Carbon", EquipmentCategory.FABRICATION,
                "C区 301 结构加工间", "核心成员", now.minusMonths(6), now.plusMonths(18),
                "参见《FDM/光固化 3D 打印机操作与堵头处理手册》",
                "256×256×256mm 成型尺寸，支持 PLA/PETG/碳纤尼龙"
        ));
        EquipmentEntity lidar = equipments.save(new EquipmentEntity(
                "EQ-SEN-001", "固态激光雷达", "Livox Mid-360", EquipmentCategory.SENSOR,
                "B区 203 感知设备柜", "指导教师", now.minusMonths(9), now.plusMonths(15),
                "参见《激光雷达（LiDAR）与深度相机标定维护手册》",
                "360° 水平视场，内置 IMU，网口供电 9-27V"
        ));
        EquipmentEntity camera = equipments.save(new EquipmentEntity(
                "EQ-SEN-002", "RGB-D 双目深度相机", "Intel RealSense D435i", EquipmentCategory.SENSOR,
                "B区 203 感知设备柜", "指导教师", now.minusMonths(11), now.plusMonths(13),
                "参见《激光雷达（LiDAR）与深度相机标定维护手册》",
                "USB-C 3.2 接口，内置六轴 IMU，0.3-3m 有效深度"
        ));
        equipments.save(new EquipmentEntity(
                "EQ-WRK-001", "恒温热风拆焊台", "Quick 861DW", EquipmentCategory.WORKBENCH,
                "B区 206 焊接与防静电区", "核心成员", now.minusMonths(18), now.plusMonths(6),
                "参见《焊接台与防静电工作区安全操作规程》",
                "1000W 无刷涡流风机，100-500℃ 精确控温"
        ));

        AccountEntity member = accounts.findByUsernameIgnoreCase("member").orElse(null);
        AccountEntity teacher = accounts.findByUsernameIgnoreCase("teacher").orElse(null);
        if (member != null && teacher != null) {
            // 1 条进行中的借用记录（让设备 #2 处于借出中）
            EquipmentBorrowEntity activeBorrow = new EquipmentBorrowEntity(
                    "BRW-DEMO-001", drone2, member, "普通成员",
                    "室内 UWB 编队定位算法联调测试", now.plusDays(4), false
            );
            activeBorrow.approve(teacher, "指导教师", "注意避开人员密集区");
            activeBorrow.checkOut();
            borrows.save(activeBorrow);
            drone2.changeStatus(EquipmentStatus.BORROWED);
            equipments.save(drone2);

            // 1 条待审批的借用申请
            borrows.save(new EquipmentBorrowEntity(
                    "BRW-DEMO-002", lidar, member, "普通成员",
                    "SLAM 建图课程实验点云采集", now.plusDays(5), false
            ));

            // 1 条维修中工单（让 3D 打印机处于维修中）
            MaintenanceTicketEntity ticket = new MaintenanceTicketEntity(
                    "MNT-DEMO-001", printer, member, "普通成员",
                    "挤出机进料打滑且喷嘴疑似半堵",
                    "打印 PETG 时挤出齿轮周期性发出咔哒声，出丝断续，已按手册尝试 250℃ 空挤仍不顺畅。",
                    MaintenanceUrgency.HIGH,
                    "依据《3D 打印机操作与堵头处理手册》初判：PETG 碳化导致 0.4mm 喷嘴局部堵塞，建议冷拉清理或更换备用 0.4mm 硬化钢喷嘴。",
                    false
            );
            ticket.startRepair(teacher, "指导教师");
            tickets.save(ticket);
            printer.changeStatus(EquipmentStatus.MAINTENANCE);
            equipments.save(printer);

            // 1 条已留作展示的普通在库设备：示波器、电源、无人机 #1、相机均 AVAILABLE
            assert drone1.getStatus() == EquipmentStatus.AVAILABLE && scope.getStatus() == EquipmentStatus.AVAILABLE
                    && psu.getStatus() == EquipmentStatus.AVAILABLE && camera.getStatus() == EquipmentStatus.AVAILABLE;
        }
    }

    private void seedConsumables() {
        AccountEntity teacher = accounts.findByUsernameIgnoreCase("teacher").orElse(null);
        List<ConsumableEntity> items = List.of(
                new ConsumableEntity("CON-BAT-001", "4S 5200mAh 航模锂电池", "14.8V 35C XT60", "电池能源", "块", 3, 5, "A区防爆电池柜 #1", "低于安全库存，需补充"),
                new ConsumableEntity("CON-PRP-001", "1045 碳纤正反桨叶套装", "10×4.5寸 一对", "无人机耗材", "套", 4, 6, "A区 102 耗材盒", "比赛季消耗快，建议提前备货"),
                new ConsumableEntity("CON-NOZ-001", "3D 打印硬化钢喷嘴", "0.4mm 高流量", "加工耗材", "个", 2, 5, "C区 301 工具抽屉", "维修高频耗材"),
                new ConsumableEntity("CON-FIL-001", "PLA+ 白色打印耗材", "1.75mm 1kg/卷", "加工耗材", "卷", 9, 4, "C区 301 防潮箱", "干燥保存，湿度<30%"),
                new ConsumableEntity("CON-SLD-001", "无铅含银焊锡丝", "0.8mm 500g", "电子耗材", "卷", 6, 3, "B区 206 焊接柜", "Sn96.5/Ag3.0/Cu0.5"),
                new ConsumableEntity("CON-CON-001", "XT60 镀金公母插头", "耐流 60A", "电子耗材", "对", 28, 10, "B区 206 元件盒", "配套热缩管使用"),
                new ConsumableEntity("CON-PRB-001", "示波器 10x 探头接地弹簧", "BNC 通用", "测试耗材", "个", 12, 5, "B区 205 附件盒", "高频测量必备"),
                new ConsumableEntity("CON-SCR-001", "M3 不锈钢内六角螺丝包", "M3×8/12/16 混合", "机械紧固", "盒", 7, 3, "C区 302 紧固件架", "机架装配常用")
        );
        for (ConsumableEntity item : items) {
            ConsumableEntity saved = consumables.save(item);
            stockLogs.save(new ConsumableStockLogEntity(
                    saved, StockLogType.INBOUND, saved.getQuantity(), saved.getQuantity(),
                    null, "实验室初始盘点建档入库", teacher, "系统初始化"
            ));
        }
    }
}
