package com.seta.teacher;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 作业题目 XML 的读写工具：生成并解析教师题目 XML。
 *
 * <p>教师题目 XML 结构（保存于 upload/hw_t/{url}.XML）：</p>
 * <pre>
 * &lt;?xml version="1.0" encoding="UTF-8"?&gt;
 * &lt;homework version="1.0"&gt;
 *   &lt;question qid="1" score="20" type="0"&gt;
 *     &lt;name&gt;选择题1&lt;/name&gt;
 *     &lt;describe&gt;下列说法正确的是：&lt;/describe&gt;
 *     &lt;choice cid="A"&gt;...&lt;/choice&gt;&lt;choice cid="B"&gt;...&lt;/choice&gt;
 *     &lt;choice cid="C"&gt;...&lt;/choice&gt;&lt;choice cid="D"&gt;...&lt;/choice&gt;
 *     &lt;answer&gt;A&lt;/answer&gt;
 *   &lt;/question&gt;
 *   &lt;question qid="2" score="20" type="1"&gt;...&lt;answer&gt;F&lt;/answer&gt;&lt;/question&gt;
 *   &lt;question qid="3" score="20" type="2"&gt;...（填空，无 answer）&lt;/question&gt;
 *   &lt;question qid="4" score="20" type="3"&gt;...（问答，无 answer）&lt;/question&gt;
 * &lt;/homework&gt;
 * &lt;/pre>
 * <p>题型：0 选择 / 1 判断 / 2 填空 / 3 问答 / 4 离线。
 * choice 仅 type=0 输出；answer 仅 type=0/1 输出。</p>
 *
 * <p>学生答案 XML（upload/hw_stu/{rurl}，由学生端写入）每个 answer 节点：
 * qid 属性 + content 子元素 + 批改后回写的 score 子元素。</p>
 *
 * <p><b>接口链路总览（本类无 HTTP端点，全部为静态工具方法）：</b></p>
 * <ul>
 *   <li>{@link #saveHomeworkXml} ← TeacherHomeworkController#publish（离线 F/G 校验通过后）
 *       与 #modify（仅 F）→ 写 upload/hw_t/{url}.XML</li>
 *   <li>{@link #load} + {@link #children} + {@link #childText} ← TeacherHomeworkController#detail、
 *       HomeworkResultController#checkAnswer / #viewAnswer → 读 upload/hw_t 与 upload/hw_stu</li>
 *   <li>{@link #loadBytes} ← 目前 com.seta.teacher 包内无调用方（保留按字节解析 XML 的能力）</li>
 *   <li>字段来源：static/teacher/homework.html 题目弹窗（qid/score/type/name/describe/
 *       choiceA-choiceD/answer），由“提交作业/更新作业”随 JSON 一起提交</li>
 * </ul>
 */
public final class HwXmlUtil {

    private HwXmlUtil() {
    }

    /**
     * 生成教师题目 XML 并保存到 hwDir/{url}.XML。
     * 转义规则：文本转义 &amp; &lt; &gt;，属性再转义双引号；
     * 声明后换行、元素间无空白，输出格式固定。
     */
    public static void saveHomeworkXml(Path hwDir, String url, List<?> questions) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
        sb.append("<homework version=\"1.0\">");
        for (Object item : questions) {
            @SuppressWarnings("unchecked")
            Map<String, Object> q = (Map<String, Object>) item;
            String type = TeacherAuth.toStr(q.get("type"));
            sb.append("<question")
                    .append(" qid=\"").append(esc(TeacherAuth.toStr(q.get("qid")), true))
                    .append("\" score=\"").append(esc(TeacherAuth.toStr(q.get("score")), true))
                    .append("\" type=\"").append(esc(type, true))
                    .append("\">");
            sb.append("<name>").append(esc(TeacherAuth.toStr(q.get("name")), false)).append("</name>");
            sb.append("<describe>").append(esc(TeacherAuth.toStr(q.get("describe")), false)).append("</describe>");
            if ("0".equals(type)) {
                sb.append("<choice cid=\"A\">").append(esc(TeacherAuth.toStr(q.get("choiceA")), false)).append("</choice>");
                sb.append("<choice cid=\"B\">").append(esc(TeacherAuth.toStr(q.get("choiceB")), false)).append("</choice>");
                sb.append("<choice cid=\"C\">").append(esc(TeacherAuth.toStr(q.get("choiceC")), false)).append("</choice>");
                sb.append("<choice cid=\"D\">").append(esc(TeacherAuth.toStr(q.get("choiceD")), false)).append("</choice>");
            }
            if ("0".equals(type) || "1".equals(type)) {
                sb.append("<answer>").append(esc(TeacherAuth.toStr(q.get("answer")), false)).append("</answer>");
            }
            sb.append("</question>");
        }
        sb.append("</homework>");
        Files.writeString(hwDir.resolve(url + ".XML"), sb.toString(), StandardCharsets.UTF_8);
    }

    /** 解析 XML 文件为 DOM */
    public static Document load(Path file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        try (InputStream in = Files.newInputStream(file)) {
            return factory.newDocumentBuilder().parse(in);
        }
    }

    /** 取根元素下所有指定名字的直接子元素 */
    public static List<Element> children(Element parent, String name) {
        List<Element> result = new ArrayList<>();
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            Node n = list.item(i);
            if (n instanceof Element e && name.equals(e.getNodeName())) {
                result.add(e);
            }
        }
        return result;
    }

    /** 取元素下第一个指定名字子元素的文本（无则空串） */
    public static String childText(Element parent, String name) {
        List<Element> list = children(parent, name);
        return list.isEmpty() ? "" : list.get(0).getTextContent();
    }

    /** 解析上传的文件字节为 DOM */
    public static Document loadBytes(byte[] bytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    /** XML 文本/属性转义（&amp; 与 &lt; &gt; 转义，属性再转义双引号） */
    private static String esc(String s, boolean attr) {
        if (s == null) {
            return "";
        }
        String r = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        if (attr) {
            r = r.replace("\"", "&quot;");
        }
        return r;
    }
}
