# 飞控与电调常见异常代码及排查指南

## 1. Pixhawk 6C 飞控 LED 状态与报错

- **双闪黄灯（Pre-arm Check Failed）**：常见于磁罗盘未校准、IMU 温漂超限或遥控器未开启。连接 QGroundControl 查看具体拒绝解锁提示。
- **快闪红灯（EKF2 Variance / Sensor Failure）**：加速度计或陀螺仪数据发散，需检查飞控减震垫是否脱落、电机轴是否弯曲引入共振。
- **常亮蓝灯（No GPS Lock）**：室内测试应将参数 `EKF2_AID_MASK` 切至光流/外部视觉，室外需等待至少 12 颗卫星。

## 2. 电调（ESC）上电蜂鸣码

- **“滴滴滴—滴—滴”正常自检**：前 3 声代表检测到电调供电，后 2 声代表油门行程校准正常。
- **持续急促单音“滴-滴-滴”**：电调未收到飞控 PWM/DShot 信号，检查信号线插头是否反插或飞控主输出口供电是否缺失。
- **单电机抽搐不转或发热**：多为三相无刷线虚焊或电调 MOS 管击穿，必须立即断电并报修，禁止反复推油门测试以防烧毁电机绕组。

## 参考来源

1. PX4 Development Team. LED Meanings (Pixhawk Series)[EB/OL]. PX4 Guide (main, 动态文档). https://docs.px4.io/main/en/getting_started/led_meanings.html（访问日期：2026-12-25）.
2. BLHeli Project. BLHeli_32 manual ARM Rev32.x[Z/OL]. GitHub（bitdump/BLHeli 仓库）. https://github.com/bitdump/BLHeli/blob/master/BLHeli_32%20ARM/BLHeli_32%20manual%20ARM%20Rev32.x.pdf（访问日期：2026-12-25）.

注：文中实验室内部阈值与操作流程参数系本实验室规程设定；以上公开资料为相关法规、标准或官方技术文档依据。
