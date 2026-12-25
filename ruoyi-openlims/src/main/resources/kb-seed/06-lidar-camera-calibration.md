# 激光雷达（LiDAR）与深度相机标定维护手册

## 1. 光学窗口清洁规范

- **Livox Mid-360 固态激光雷达**与 **Intel RealSense D435i 深度相机**均属精密光学设备，严禁徒手触摸视窗玻璃或用普通纸巾干擦。
- 清洁时必须先用气吹吹除浮尘，再使用镜头专用无尘布蘸取少量无水乙醇由中心向外单向轻拭。

## 2. 供电与通信排查

- **Livox Mid-360**：标准供电范围 **9V—27V DC**（推荐 12V 稳压供电），默认静态网段 `192.168.1.1xx`，宿主机网卡需配置同网段静态 IP `192.168.1.50` 并关闭防火墙拦截 UDP 端口 `56000—56500`。
- **RealSense D435i**：必须使用支持 USB 3.2 Gen1 的 Type-C 数据线（接在 USB 2.0 口会导致深度流帧率骤降或报错 `Frame didn't arrive`）。

## 3. 报修判定

- 若确认供电电压在 12V±0.5V、网线正常且 `ping` 雷达 IP 持续丢包超过 30 秒，或雷达内部电机异响/点云呈大片扇形盲区，禁止自行拆封外壳，应立即创建维修工单送修。

## 参考来源

1. Livox Technology Company Limited. Livox Mid-360 User Manual v1.0[Z]. 2023-01. https://terra-1-g.djicdn.com/65c028cd298f4669a7f0e40e50ba1131/Mid360/Livox_Mid-360_User_Manual_EN.pdf（访问日期：2026-12-25）.
2. RealSense, Inc. RealSense Product Family D400 Series Datasheet, Revision 020（Document Number 37029）[Z]. 2025-08. https://realsenseai.com/download/21345/（访问日期：2026-12-25）.

注：文中实验室内部阈值与操作流程参数系本实验室规程设定；以上公开资料为相关法规、标准或官方技术文档依据。
