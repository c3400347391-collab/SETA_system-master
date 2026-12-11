package com.seta.admin;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * admin 模块 Excel 批量导入服务 —— 基于 Apache POI 实现。
 *
 * <p>本服务支撑的导入端点：</p>
 * <ul>
 *   <li>admin/admin_course_student_insert1 —— 课程班级导入选课名单（写 attend 表）</li>
 *   <li>admin/admin_teacher_student_insert1 —— 教师班级导入选课名单（写 attend 表）</li>
 *   <li>admin/admin_student_insert1 —— 批量导入学生（写 student + student_info 表）</li>
 * </ul>
 *
 * <p>读取规则（三个导入页完全一致）：</p>
 * <ul>
 *   <li>读取工作簿第 0 个 sheet；</li>
 *   <li>从第 2 行开始逐行读取（1-based，即第 1 行视为表头跳过）；</li>
 *   <li>每行从 A 列读到最高列，各单元格值逐格取值；</li>
 *   <li>第 1 列（A）= 学号 username；批量导入学生时第 2 列（B）= 姓名 name。</li>
 * </ul>
 *
 * <p>实现说明：使用 POI WorkbookFactory.create 读取，同时兼容 .xls(HSSF) 与 .xlsx(XSSF)。
 * 文件通过 MultipartFile 直接从内存解析，不落盘。</p>
 *
 * <p><b>接口链路总览（本类无 @GetMapping/@PostMapping，是三个导入端点的共用服务）：</b></p>
 * <ul>
 *   <li>admin_course_student_insert.html 上传表单（multipart 字段 file）
 *       → POST /admin/admin_course_student_insert1 → {@link AdminCourseController#studentInsert1}
 *       → {@link #importAttendList(InputStream, String)} → 读 student、写 attend（clid 取自 session）</li>
 *   <li>admin_teacher_student_insert.html 上传表单 → POST /admin/admin_teacher_student_insert1
 *       → AdminTeacherController#studentInsert1 → {@link #importAttendList(InputStream, String)}
 *       → 读 student、写 attend（clid 取自 session）</li>
 *   <li>admin_student.html「批量导入」表单 → POST /admin/admin_student_insert1
 *       → AdminStudentController#studentInsert1 → {@link #importStudents(InputStream)}
 *       → 读/写 student，再写 student_info（初始密码=学号，性别 'X'、学院/专业 '未填写'）</li>
 * </ul>
 * <p>数据表：student、student_info、attend。本类不渲染页面、不做登录校验：
 * 权限由上述三个 Controller端点各自负责，失败时由它们回 alert('Error!') 片段。</p>
 */
@Service
public class AdminExcelImportService {

    private final JdbcTemplate jdbc;

    public AdminExcelImportService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 读取整个 sheet，返回每行的单元格字符串数组（下标 0 = A 列）。
     * 行范围：索引 1 .. lastRowNum（即表格第 2 行 .. 最后一行）。
     */
    public List<String[]> readRows(InputStream in) throws IOException {
        List<String[]> rows = new ArrayList<>();
        try (Workbook wb = WorkbookFactory.create(in)) {
            Sheet sheet = wb.getSheetAt(0);
            int lastRowNum = sheet.getLastRowNum(); // 0-based，最后一行下标
            int colCount = 0; // 全表最大列数
            for (Row r : sheet) {
                if (r != null && r.getLastCellNum() > colCount) {
                    colCount = r.getLastCellNum();
                }
            }
            for (int j = 1; j <= lastRowNum; j++) {
                Row row = sheet.getRow(j);
                String[] cells = new String[Math.max(colCount, 1)];
                for (int k = 0; k < cells.length; k++) {
                    cells[k] = cellValue(row == null ? null : row.getCell(k));
                }
                rows.add(cells);
            }
        }
        return rows;
    }

    /**
     * 导入选课名单 —— POST /admin/admin_course_student_insert1 与 /admin/admin_teacher_student_insert1。
     *
     * <p>对每一行的处理：</p>
     * <ul>
     *   <li>按 A 列学号查 student 表得 sid：select sid from student where username=…；
     *       学号不存在则跳过该行；</li>
     *   <li>对该 sid：先查 attend 是否已有 (sid,clid) 记录，已有则 break 跳过该学生（去重规则）；
     *       否则 insert into attend values (sid,clid,null)。</li>
     * </ul>
     *
     * @param in   上传的 Excel 输入流
     * @param clid 班级 id（来自 session，由导入选课名单页写入）
     */
    public void importAttendList(InputStream in, String clid) throws IOException {
        for (String[] strs : readRows(in)) {
            String username = at(strs, 0);
            List<Map<String, Object>> students =
                    jdbc.queryForList("select sid from student where username=?", username);
            for (Map<String, Object> stu : students) {
                String sid = String.valueOf(stu.get("sid"));
                List<Map<String, Object>> exist =
                        jdbc.queryForList("select * from attend where sid=? and clid=?", sid, clid);
                if (!exist.isEmpty()) {
                    break; // 已存在选课记录则跳过该学生
                }
                // 未选课：insert into attend(sid,clid,gid=null)
                jdbc.update("insert into attend (sid,clid,gid) values (?,?,null)", sid, clid);
            }
            // 学号不存在：跳过该行，直接处理下一行
        }
    }

    /**
     * 批量导入学生 —— POST /admin/admin_student_insert1。
     *
     * <p>对每一行的处理：</p>
     * <ul>
     *   <li>A 列=学号、B 列=姓名；select * from student where username=… 已存在则 continue 跳过（去重规则）；</li>
     *   <li>insert into student (sid,username,password,verified_email,verified_phone)
     *       values (null,学号,学号,0,0)（初始密码=学号）；</li>
     *   <li>再查回 sid，insert into student_info (sid,name,gender,college,major)
     *       values (sid,姓名,'X','未填写','未填写')。</li>
     * </ul>
     */
    public void importStudents(InputStream in) throws IOException {
        for (String[] strs : readRows(in)) {
            String username = at(strs, 0);
            String name = at(strs, 1);
            List<Map<String, Object>> exist =
                    jdbc.queryForList("select * from student where username=?", username);
            if (!exist.isEmpty()) {
                continue; // 学号已存在则跳过该行
            }
            jdbc.update("insert into student (sid,username,password,verified_email,verified_phone) "
                            + "values (null,?,?,0,0)",
                    username, username);
            List<Map<String, Object>> sids =
                    jdbc.queryForList("select sid from student where username=?", username);
            for (Map<String, Object> stu : sids) {
                jdbc.update("insert into student_info (sid,name,gender,college,major) "
                                + "values (?,?,'X','未填写','未填写')",
                        stu.get("sid"), name);
            }
        }
    }

    /**
     * 逐单元格取值，统一转成字符串：
     * 文本原样返回；数值若为整数则去掉小数点（学号常见）；空单元格/无单元格返回空串。
     */
    private String cellValue(Cell cell) {
        if (cell == null) {
            return "";
        }
        switch (cell.getCellType()) {
            case STRING:
                return cell.getStringCellValue();
            case NUMERIC:
                double d = cell.getNumericCellValue();
                if (d == Math.rint(d)) {
                    return String.valueOf((long) d);
                }
                return String.valueOf(d);
            case BOOLEAN:
                return String.valueOf(cell.getBooleanCellValue());
            case FORMULA:
                return cell.getCellFormula();
            default:
                return "";
        }
    }

    /** 取数组指定下标，越界返回空串 */
    private static String at(String[] arr, int idx) {
        return (idx < arr.length && arr[idx] != null) ? arr[idx] : "";
    }
}
