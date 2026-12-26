package cn.openlims.platform.ai.service;

import cn.openlims.platform.ai.api.AiModels;
import cn.openlims.platform.ai.model.AiEnums.SkillSource;
import cn.openlims.platform.ai.model.AiSkillEntity;
import cn.openlims.platform.ai.repository.AiSkillRepository;
import cn.openlims.platform.common.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@Service
public class AiSkillService {

    private final AiSkillRepository skills;

    public AiSkillService(AiSkillRepository skills) {
        this.skills = skills;
    }

    /** 启动时自动扫描仓库 AI技能预设/ 目录并导入（同名不覆盖页面修改）。 */
    @Transactional
    public void syncFromSkillsDirectory() {
        List<Path> candidates =
                List.of(Path.of("AI技能预设"), Path.of("../AI技能预设"), Path.of("../../AI技能预设"));
        Path dir = candidates.stream().filter(Files::isDirectory).findFirst().orElse(null);
        if (dir == null) return;
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(path -> path.toString().endsWith(".md")).forEach(this::importSkillFile);
        } catch (Exception ignored) {
            // Skip if directory is unreadable.
        }
    }

    private void importSkillFile(Path file) {
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            String fileName = file.getFileName().toString().replaceFirst("\\.md$", "");
            String name = fileName;
            String title = fileName;
            String description = "实验室业务标准作业技能";
            String body = raw;
            if (raw.startsWith("---")) {
                int end = raw.indexOf("---", 3);
                if (end > 3) {
                    String header = raw.substring(3, end);
                    body = raw.substring(end + 3).trim();
                    for (String line : header.split("\n")) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("name:")) name = trimmed.substring(5).trim();
                        else if (trimmed.startsWith("title:")) title = trimmed.substring(6).trim();
                        else if (trimmed.startsWith("description:")) description = trimmed.substring(12).trim();
                    }
                }
            }
            if (!skills.existsBySkillNameIgnoreCase(name)) {
                skills.save(new AiSkillEntity(name, title, description, body, SkillSource.FILE));
            }
        } catch (Exception ignored) {
            // Ignore malformed skill file.
        }
    }

    @PreAuthorize("hasAuthority('AI_USE')")
    @Transactional(readOnly = true)
    public List<AiModels.SkillView> listSkills() {
        return skills.findAllByOrderBySkillNameAsc().stream().map(this::toView).toList();
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public AiModels.SkillView createSkill(AiModels.SkillRequest request) {
        String name = request.skillName().trim();
        if (skills.existsBySkillNameIgnoreCase(name)) {
            throw new ApiException(HttpStatus.CONFLICT, "技能标识已存在：" + name);
        }
        AiSkillEntity saved = skills.save(new AiSkillEntity(
                name, request.displayTitle().trim(), request.description().trim(),
                request.content().trim(), SkillSource.MANUAL
        ));
        return toView(saved);
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public AiModels.SkillView updateSkill(UUID id, AiModels.SkillRequest request) {
        AiSkillEntity entity = skills.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "技能不存在"));
        entity.update(
                request.displayTitle().trim(),
                request.description().trim(),
                request.content().trim(),
                request.enabled() == null ? entity.isEnabled() : request.enabled()
        );
        return toView(skills.save(entity));
    }

    @PreAuthorize("hasAuthority('AI_MANAGE')")
    @Transactional
    public void deleteSkill(UUID id) {
        if (!skills.existsById(id)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "技能不存在");
        }
        skills.deleteById(id);
    }

    @Transactional(readOnly = true)
    public String buildAvailableSkillsPrompt() {
        List<AiSkillEntity> active = skills.findByEnabledTrueOrderBySkillNameAsc();
        if (active.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("\n<available_skills>\n");
        sb.append("当用户问题匹配以下任一业务技能时，请先调用 activate_skill(skillName) 工具加载完整 SOP 并严格按其步骤与格式执行：\n");
        for (AiSkillEntity skill : active) {
            sb.append("- ").append(skill.getSkillName()).append("（").append(skill.getDisplayTitle()).append("）：")
                    .append(skill.getDescription()).append('\n');
        }
        sb.append("</available_skills>\n");
        return sb.toString();
    }

    @Transactional(readOnly = true)
    public String activateSkill(String skillName) {
        AiSkillEntity skill = skills.findBySkillNameIgnoreCase(skillName == null ? "" : skillName.trim())
                .filter(AiSkillEntity::isEnabled)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "未找到已启用的技能：" + skillName));
        return "【已激活技能：" + skill.getDisplayTitle() + " (" + skill.getSkillName() + ")】\n\n" + skill.getContent();
    }

    private AiModels.SkillView toView(AiSkillEntity s) {
        return new AiModels.SkillView(
                s.getId(), s.getSkillName(), s.getDisplayTitle(),
                s.getDescription(), s.getContent(), s.getSource(), s.isEnabled(), s.getUpdatedAt()
        );
    }
}
