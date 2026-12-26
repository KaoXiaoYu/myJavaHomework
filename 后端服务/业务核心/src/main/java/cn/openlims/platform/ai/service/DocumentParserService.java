package cn.openlims.platform.ai.service;

import cn.openlims.platform.common.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 文档上传即解析服务：支持 Markdown / TXT / CSV / Word(.docx) / 基础 PDF 文本提取。
 */
@Service
public class DocumentParserService {

    private static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024;
    private static final Pattern PDF_TEXT_LITERAL = Pattern.compile("\\(([^()\\\\]{2,})\\)\\s*Tj");

    public ParsedDocument parse(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "请先选择要上传的知识库文档");
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "单个知识库文档不能超过 10MB");
        }
        String fileName = file.getOriginalFilename() == null ? "document.txt" : file.getOriginalFilename().trim();
        String lower = fileName.toLowerCase(Locale.ROOT);
        try {
            byte[] bytes = file.getBytes();
            String sourceType;
            String text;
            if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
                sourceType = "MARKDOWN";
                text = new String(bytes, StandardCharsets.UTF_8);
            } else if (lower.endsWith(".txt") || lower.endsWith(".csv") || lower.endsWith(".json")) {
                sourceType = "TEXT";
                text = new String(bytes, StandardCharsets.UTF_8);
            } else if (lower.endsWith(".docx")) {
                sourceType = "DOCX";
                text = extractDocx(bytes);
            } else if (lower.endsWith(".pdf")) {
                sourceType = "PDF";
                text = extractBasicPdf(bytes);
            } else {
                throw new ApiException(HttpStatus.BAD_REQUEST, "当前仅支持上传 .md / .txt / .docx / .pdf 格式文档");
            }
            String cleaned = text.replace("\u0000", "").trim();
            if (cleaned.isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "未能从文档中提取有效文本（扫描版 PDF 建议先转为 Markdown 后上传）");
            }
            return new ParsedDocument(fileName, sourceType, cleaned);
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "解析上传文档失败：" + e.getMessage());
        }
    }

    private String extractDocx(byte[] bytes) throws Exception {
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("word/document.xml".equals(entry.getName())) {
                    byte[] xmlBytes = zis.readAllBytes();
                    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
                    factory.setNamespaceAware(true);
                    Document doc = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));
                    NodeList paragraphs = doc.getElementsByTagNameNS("*", "p");
                    StringBuilder sb = new StringBuilder();
                    for (int i = 0; i < paragraphs.getLength(); i++) {
                        String line = paragraphs.item(i).getTextContent();
                        if (line != null && !line.isBlank()) {
                            sb.append(line.trim()).append('\n');
                        }
                    }
                    return sb.toString();
                }
            }
        }
        throw new IOException("docx 文件缺少 word/document.xml");
    }

    private String extractBasicPdf(byte[] bytes) {
        String raw = new String(bytes, StandardCharsets.ISO_8859_1);
        Matcher matcher = PDF_TEXT_LITERAL.matcher(raw);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            sb.append(matcher.group(1)).append('\n');
        }
        return sb.toString();
    }

    public record ParsedDocument(String fileName, String sourceType, String content) { }
}
