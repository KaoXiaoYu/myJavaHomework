package cn.openlims.platform.ai.model;

public final class AiEnums {
    private AiEnums() { }

    public enum ModelProvider {
        DEEPSEEK("DeepSeek"),
        QWEN("通义千问 (DashScope)"),
        OPENAI_COMPATIBLE("OpenAI 兼容接口");

        private final String label;
        ModelProvider(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum ModelType {
        LLM("对话模型"),
        EMBEDDING("向量模型");

        private final String label;
        ModelType(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum SkillSource {
        FILE("本地 AI技能预设/ 目录"),
        MANUAL("管理台创建");

        private final String label;
        SkillSource(String label) { this.label = label; }
        public String label() { return label; }
    }

    public enum BusinessContextType {
        GENERAL("通用助手"),
        EQUIPMENT("设备台账"),
        BORROWING("借用申请"),
        MAINTENANCE("维修工单"),
        CONSUMABLE("耗材库存");

        private final String label;
        BusinessContextType(String label) { this.label = label; }
        public String label() { return label; }
    }
}
