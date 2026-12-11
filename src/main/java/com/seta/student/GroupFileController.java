package com.seta.student;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.seta.util.SetaUtil;
import com.seta.util.UploadDir;

import jakarta.servlet.http.HttpSession;

/**
 * 小组文件共享区（增量功能，对应调研问卷第 71 题）。
 *
 * <p>问卷依据：第 71 题「是否需要独立小组文件共享区（区别于作业提交）」— 100% 需要；
 * 第 14 题「小组讨论板块最需要的功能」中「小组文件共享」占 80%。</p>
 *
 * <p>与作业提交、课程资料分开存放（upload/group/），只有本组组员与任课教师可见。
 * 权限：学生必须在 attend 表中属于该 gid；上传者本人或组长可删除。</p>
 *
 * <p><b>接口链路总览：</b>唯一前端入口是 static/student/Group_files.html（地址栏 ?gid=xxx，
 * 页面内 IIFE 直接 fetch，未挂导航菜单）：</p>
 * <ul>
 *   <li>页面 load()/刷新按钮 → GET /student/group/file/list
 *       → {@link #list(Integer, HttpSession)} → group_file LEFT JOIN student_info + study_group/attend
 *       → JSON {group,is_leader,files[{...,can_delete}]} → 渲染文件表格 #fileRows</li>
 *   <li>「选择文件上传」/拖拽 → POST /student/group/file/upload（multipart gid+file）
 *       → {@link #upload(Integer, MultipartFile, HttpSession)} → 落盘 upload/group/{32位随机串}
 *       → INSERT group_file → JSON {file_id,msg}</li>
 *   <li>文件链接与「下载」按钮 → GET /student/group/file/download?file_id=
 *       → {@link #download(Integer, HttpSession)} → 校验组员身份后回传附件流（attachment 下载）</li>
 *   <li>列表行「删除」按钮（can_delete 时显示）→ POST /student/group/file/delete（JSON body {file_id}）
 *       → {@link #delete(String, HttpSession)} → DELETE group_file + 物理删除文件</li>
 * </ul>
 * <p>全部端点要求 session.userType == "student"；非组员返回 605，非上传者/组长删除返回 606。</p>
 */
@RestController
public class GroupFileController {

    private static final long MAX_SIZE = 200L * 1024 * 1024;

    private final JdbcTemplate jdbc;
    private final UploadDir uploadDir;

    public GroupFileController(JdbcTemplate jdbc, UploadDir uploadDir) {
        this.jdbc = jdbc;
        this.uploadDir = uploadDir;
    }

    // ==================== 列表 ====================

    // 链路：static/student/Group_files.html 的 load()（页面加载/上传成功后/点「刷新」）GET ?gid=xxx
    //       功能：列出本组共享文件（uploadtime 倒序）并算出每条 can_delete（组长或上传者）
    //       去向：myGroup() 校验组员 → group_file LEFT JOIN student_info（上传者姓名）
    //       权限：学生登录且属于该 gid；否则 code=410/601/605（页面显示「无法访问」）
    @GetMapping(value = "/student/group/file/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> list(@RequestParam(value = "gid", required = false) Integer gid,
                                    HttpSession session) {
        Integer sid = studentId(session);
        if (sid == null) {
            return fail(410, "没有登录的学生");
        }
        if (gid == null) {
            return fail(601, "缺少参数：gid");
        }
        Map<String, Object> group = myGroup(sid, gid);
        if (group == null) {
            return fail(605, "你不在该小组中，无法查看小组文件");
        }
        List<Map<String, Object>> files = jdbc.queryForList(
                "SELECT f.file_id, f.name, f.size, f.url, f.uploader_sid, "
                        + "DATE_FORMAT(f.uploadtime,'%Y-%m-%d %H:%i') AS uploadtime, "
                        + "si.name AS uploader_name "
                        + "FROM group_file f LEFT JOIN student_info si ON si.sid = f.uploader_sid "
                        + "WHERE f.gid = ? ORDER BY f.uploadtime DESC", gid);
        boolean isLeader = ((Number) group.get("teamleader_id")).intValue() == sid;
        for (Map<String, Object> f : files) {
            f.put("can_delete", isLeader
                    || ((Number) f.get("uploader_sid")).intValue() == sid);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("group", group);
        body.put("is_leader", isLeader);
        body.put("files", files);
        return ok(body);
    }

    // ==================== 上传 ====================

    // 链路：static/student/Group_files.html 的 upload()（选择文件 / 拖拽到 #dropZone）→ FormData{gid,file} POST
    //       功能：把文件存入 upload/group/ 并登记到数据库，单文件上限 200MB
    //       去向：Files.copy 到 upload/group/{32位随机串} → INSERT group_file(gid,clid,uploader_sid,name,url,size,uploadtime)
    //       权限：学生登录且属于该 gid；失败 code=410/601/602/605，前端 toast 提示
    @PostMapping(value = "/student/group/file/upload", produces = "application/json;charset=UTF-8")
    public Map<String, Object> upload(@RequestParam(value = "gid", required = false) Integer gid,
                                      @RequestParam(value = "file", required = false) MultipartFile file,
                                      HttpSession session) {
        Integer sid = studentId(session);
        if (sid == null) {
            return fail(410, "没有登录的学生");
        }
        if (gid == null) {
            return fail(601, "缺少参数：gid");
        }
        Map<String, Object> group = myGroup(sid, gid);
        if (group == null) {
            return fail(605, "你不在该小组中，无法上传");
        }
        if (file == null || file.isEmpty()) {
            return fail(601, "请选择要上传的文件");
        }
        if (file.getSize() > MAX_SIZE) {
            return fail(601, "文件超过 200MB 限制");
        }
        String origin = file.getOriginalFilename() == null ? "file" : file.getOriginalFilename();
        if (origin.length() > 120) {
            origin = origin.substring(origin.length() - 120);
        }
        String stored = SetaUtil.randomKey(32);
        Path dir = uploadDir.resolve("group");
        try {
            Files.copy(file.getInputStream(), dir.resolve(stored),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            return fail(602, "文件保存失败");
        }
        int clid = ((Number) group.get("clid")).intValue();
        jdbc.update("INSERT INTO group_file(gid, clid, uploader_sid, name, url, size, uploadtime) "
                        + "VALUES(?, ?, ?, ?, ?, ?, ?)",
                gid, clid, sid, origin, stored, (int) file.getSize(), SetaUtil.now());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("file_id", jdbc.queryForObject("SELECT LAST_INSERT_ID()", Integer.class));
        body.put("msg", "上传成功");
        return ok(body);
    }

    // ==================== 下载 ====================

    // 链路：static/student/Group_files.html 文件名链接与「下载」按钮（浏览器直接跳转 ?file_id=）
    //       功能：校验组员身份后以附件形式回传文件流，文件名用 RFC 5987 编码保留中文
    //       去向：group_file（取 name/url/gid）→ upload/group/{url} → ResponseEntity 附件
    //       权限：学生登录 + 属于该 gid；否则 401/400/403/404 纯文本 fail_no_user/fail_no_file/fail_no_permission
    @GetMapping("/student/group/file/download")
    public ResponseEntity<?> download(@RequestParam(value = "file_id", required = false) Integer fileId,
                                      HttpSession session) {
        Integer sid = studentId(session);
        if (sid == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.TEXT_PLAIN).body("fail_no_user");
        }
        if (fileId == null) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .contentType(MediaType.TEXT_PLAIN).body("fail_no_file");
        }
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT name, url, gid FROM group_file WHERE file_id = ?", fileId);
        if (rows.isEmpty()) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.TEXT_PLAIN).body("fail_no_file");
        }
        Map<String, Object> row = rows.get(0);
        int gid = ((Number) row.get("gid")).intValue();
        if (myGroup(sid, gid) == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.TEXT_PLAIN).body("fail_no_permission");
        }
        Path path = uploadDir.resolve("group").resolve(String.valueOf(row.get("url")));
        if (!Files.exists(path)) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .contentType(MediaType.TEXT_PLAIN).body("fail_no_file");
        }
        byte[] data;
        try {
            data = Files.readAllBytes(path);
        } catch (IOException e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .contentType(MediaType.TEXT_PLAIN).body("fail_read");
        }
        String name = String.valueOf(row.get("name"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.set("Content-Disposition", "attachment; filename=\"download\"; filename*=UTF-8''"
                + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8)
                        .replace("+", "%20"));
        return new ResponseEntity<>(data, headers, HttpStatus.OK);
    }

    // ==================== 删除 ====================

    // 链路：static/student/Group_files.html #fileRows 上 .btn-del 点击（confirm 后）→ fetch POST JSON {file_id}
    //       功能：删除共享文件记录并删物理文件，成功后 load() 重新拉列表
    //       去向：SELECT group_file（gid/uploader_sid/url）→ DELETE group_file → Files.deleteIfExists(upload/group/url)
    //       权限：组员 + （上传者本人或组长）；否则 code=410/411/600/601/605/606
    @PostMapping(value = "/student/group/file/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody(required = false) String raw, HttpSession session) {
        Integer sid = studentId(session);
        if (sid == null) {
            return fail(410, "没有登录的学生");
        }
        Map<String, Object> obj;
        try {
            obj = SetaUtil.parseJson(raw);
        } catch (Exception e) {
            return fail(411, "需要JSON数据");
        }
        if (obj == null || obj.get("file_id") == null) {
            return fail(601, "缺少参数：file_id");
        }
        int fileId = SetaUtil.getInt(obj, "file_id");
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT gid, uploader_sid, url FROM group_file WHERE file_id = ?", fileId);
        if (rows.isEmpty()) {
            return fail(600, "文件不存在");
        }
        Map<String, Object> row = rows.get(0);
        int gid = ((Number) row.get("gid")).intValue();
        Map<String, Object> group = myGroup(sid, gid);
        if (group == null) {
            return fail(605, "你不在该小组中");
        }
        boolean isLeader = ((Number) group.get("teamleader_id")).intValue() == sid;
        boolean isUploader = ((Number) row.get("uploader_sid")).intValue() == sid;
        if (!isLeader && !isUploader) {
            return fail(606, "只有上传者或组长可以删除");
        }
        jdbc.update("DELETE FROM group_file WHERE file_id = ?", fileId);
        try {
            Files.deleteIfExists(uploadDir.resolve("group").resolve(String.valueOf(row.get("url"))));
        } catch (IOException ignored) {
            // 数据库记录已删除，物理文件删除失败不影响使用
        }
        return ok("");
    }

    // ==================== 内部 ====================

    private Integer studentId(HttpSession session) {
        Object id = session.getAttribute("userID");
        Object type = session.getAttribute("userType");
        if (id == null || !"student".equals(String.valueOf(type))) {
            return null;
        }
        return ((Number) id).intValue();
    }

    /** 学生必须属于该小组，返回小组信息（含 clid、teamleader_id） */
    private Map<String, Object> myGroup(int sid, int gid) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT sg.gid, sg.clid, sg.gname, sg.teamleader_id "
                        + "FROM study_group sg JOIN attend a ON a.gid = sg.gid AND a.clid = sg.clid "
                        + "WHERE sg.gid = ? AND a.sid = ?", gid, sid);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static Map<String, Object> ok(Object body) {
        return SetaUtil.json("code", 0, "msg", "ok", "body", body);
    }

    private static Map<String, Object> fail(int code, String msg) {
        return SetaUtil.json("code", code, "msg", msg, "body", "");
    }
}