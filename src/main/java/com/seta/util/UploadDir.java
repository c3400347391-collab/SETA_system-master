package com.seta.util;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 文件上传根目录管理。
 *
 * <p>上传文件保存在站点上级的 upload/ 目录中，子目录包括：</p>
 * <ul>
 *   <li>hw_stu/ —— 学生提交的作业文件（离线作业、在线作业答案 XML）</li>
 *   <li>hw_t/   —— 教师布置作业生成的题目 XML 文件</li>
 *   <li>material/ —— 课程课件文件</li>
 * </ul>
 * 根目录可在 application.yml 中配置（seta.upload-dir），
 * 默认为运行目录下的 ./upload，各子目录按需自动创建。
 *
 * <p><b>接口链路总览（本类无 HTTP端点，是上传/下载类端点的落盘目录来源）：</b></p>
 * <ul>
 *   <li>{@code hw_t/} ← 教师布置/修改作业：TeacherHomeworkController 写 {@code <url>.XML} 题目文件；
 *       HomeworkController（学生打开作业页）、HomeworkResultController（批改页）读回该 XML</li>
 *   <li>{@code hw_stu/} ← 学生交作业：HomeworkController 写答案 XML；HomeworkResultController 读写答案 XML</li>
 *   <li>{@code material/} ← 课件：MaterialController#upload 存文件、下载/预览/删除按 material.url 定位</li>
 *   <li>{@code group/} ← 小组文件共享区：GroupFileController 上传/下载/删除 group_file.url 对应文件</li>
 *   <li>{@code csv/} ← 成绩导出：HomeworkResultController 生成 CSV（文件名 randomKey(32)）</li>
 *   <li>配置来源：application.yml {@code seta.upload-dir: ./upload}；目录不存在时 {@link #resolve(String)} 自动创建</li>
 * </ul>
 */
@Component
public class UploadDir {

    @Value("${seta.upload-dir}")
    private String root;

    /**
     * 取得某个子目录对应的真实路径，并确保目录存在（不存在则自动创建）。
     * 被 MaterialController（material）、HomeworkController（hw_stu/hw_t）、
     * TeacherHomeworkController（hw_t）、HomeworkResultController（hw_stu/hw_t/csv）、
     * GroupFileController（group）调用；只创建目录，不读写文件内容。
     *
     * @param sub 子目录名，如 "hw_stu"、"hw_t"、"material"；可为空表示根目录
     */
    public Path resolve(String sub) {
        Path path = (sub == null || sub.isBlank())
                ? Paths.get(root)
                : Paths.get(root, sub);
        try {
            Files.createDirectories(path);
        } catch (IOException e) {
            throw new RuntimeException("无法创建上传目录: " + path.toAbsolutePath(), e);
        }
        return path;
    }
}
