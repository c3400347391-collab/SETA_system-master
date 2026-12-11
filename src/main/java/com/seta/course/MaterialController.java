package com.seta.course;

import com.seta.util.SetaUtil;
import com.seta.util.UploadDir;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 课程资料接口 —— 包含以下 8 个端点：
 * <ul>
 *   <li>list             → {@link #list(String, HttpSession)}</li>
 *   <li>upload           → {@link #upload(MultipartFile, String, String, HttpSession)}</li>
 *   <li>download         → {@link #download(Integer, HttpSession)}</li>
 *   <li>student_download → {@link #studentDownload(Integer, HttpSession)}</li>
 *   <li>student_preview  → {@link #studentPreview(Integer, HttpSession)}</li>
 *   <li>delete           → {@link #delete(String, HttpSession)}</li>
 *   <li>rename           → {@link #rename(String, HttpSession)}</li>
 *   <li>addFolder        → {@link #addFolder(String, HttpSession)}</li>
 * </ul>
 *
 * <p>存储模型（material 表）：type='ROOT' 为每课程唯一的根目录、'FOLDER' 为文件夹、
 * 其余（AUDIO/VIDEO/EXE/RAR/PICTURE/DOCUMENT/OTHER）为文件；father=父目录 mid（根为 0）；
 * 文件实体保存在 upload/material/ 下，url 字段为 32 位随机文件名，name 为原始文件名。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>教师课程页 static/teacher/course.html#get_show_material_folder()
 *       → POST /course/material/list → {@link #list(String, HttpSession)}
 *       → material（type 过滤 FOLDER/ROOT 与文件）→ JSON body.info 数组 → 页面资料表格</li>
 *   <li>同页 #upload_material()（“上传”按钮 → #modal-container-upload 弹窗 FormData）
 *       → POST /course/material/upload → {@link #upload(MultipartFile, String, String, HttpSession)}
 *       → 写 material + upload/material/{32 位随机名} → JSON {"code":0,"msg":"ok"}</li>
 *   <li>同页 #select_material(mid) → window.open("../course/material/download?mid=")
 *       → {@link #download(Integer, HttpSession)} → material + upload/material/ → 文件流（octet-stream）</li>
 *   <li>同页 #delete_material(mid) → POST /course/material/delete → {@link #delete(String, HttpSession)}
 *       → DELETE material → JSON</li>
 *   <li>同页 #edit_material(mid)（重命名弹窗）→ POST /course/material/rename
 *       → {@link #rename(String, HttpSession)} → UPDATE material.name → JSON</li>
 *   <li>同页 #add_folder_material()（“新建文件夹”按钮 #add_folder_btn）
 *       → POST /course/material/addFolder → {@link #addFolder(String, HttpSession)}
 *       → INSERT material(type='FOLDER') → JSON</li>
 *   <li>学生课程主页 static/student/Course_main.html#download_material(mid)
 *       → GET /course/material/student_download → {@link #studentDownload(Integer, HttpSession)}
 *       → material（download 计数）+ upload/material/ → 文件流或文本 fail_no_user/fail_no_material</li>
 *   <li>同页 #material_preview(mid)（.pdf 文档的“预览”）
 *       → GET /course/material/student_preview → {@link #studentPreview(Integer, HttpSession)}
 *       → upload/material/ 复制为原名后以 application/pdf 输出</li>
 * </ul>
 * <p>权限分层：教师走 teacherHasMaterial/teacherInCourse（错误码 9/5），助教先 getTidFromTA
 * 再按 p_ma_upload/p_ma_modify/p_ma_delete 权限位放行；学生下载/预览仅校验 session userID。</p>
 */
@RestController
public class MaterialController {

    /** 上传文件大小上限：102400000 字节 */
    private static final long MAX_SIZE = 102400000L;

    private final CourseSupport support;
    private final UploadDir uploadDir;

    public MaterialController(CourseSupport support, UploadDir uploadDir) {
        this.support = support;
        this.uploadDir = uploadDir;
    }

    // ==================== course/material/list ====================

    /**
     * 列出某目录下的资料（教师/助教）。
     * 请求：POST JSON {father, coid}；father=-1（或空）时回退到该课程 ROOT 目录的 mid；
     * 返回 {"code":0,"msg":"ok","body":{"info":[{mid,type,size,download,name,upload_time},...]}}。
     * 注意行键为 upload_time，用 SQL 别名保持一致。
     */
    // 链路：teacher/course.html 的 get_show_material_folder()（资料面板刷新/切换目录）
    //       → POST /course/material/list（postJSON，contentType application/text 传 JSON {father,coid}）
    //       → 本方法查 material（father=faMid 且 coid），uploadtime 别名 upload_time
    //       → {"code":0,"msg":"ok","body":{"info":[mid,type,size,download,name,upload_time]}} → #material_list 表格
    @PostMapping(value = "/course/material/list", produces = "application/json;charset=UTF-8")
    public Map<String, Object> list(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "father", "coid");
        int faMid = SetaUtil.getInt(obj, "father");
        int coid = SetaUtil.getInt(obj, "coid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherInCourse(uid, coid);
        } else {
            int taid = uid;
            support.getTidFromTA(taid);          // 先取 tid（返回值仅用于插入类操作）
            support.TAInCourse(taid, coid);
        }

        // 查课程根目录（SELECT mid FROM material WHERE type = 'ROOT' AND coid = ?）
        int rootMid = -1;
        List<Map<String, Object>> rootRows = support.q(
                "SELECT mid FROM material WHERE type = 'ROOT' AND coid = ?", 535, coid);
        if (!rootRows.isEmpty()) {
            rootMid = ((Number) rootRows.get(0).get("mid")).intValue();
        }
        // father 为 -1 或未传时，回退到课程 ROOT 目录的 mid
        if (faMid == -1) {
            faMid = rootMid;
        }

        List<Map<String, Object>> info = support.q(
                "SELECT mid, type, size, download, name, uploadtime AS upload_time "
                        + "FROM material WHERE father = ? AND coid = ?", 536, faMid, coid);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("info", info);
        return CourseSupport.ok(body);
    }

    // ==================== course/material/upload ====================

    /**
     * 上传课程资料（教师/助教）。
     * 前端 teacher/course.html 以 FormData 提交：字段 file[]（文件）、mid（父目录）、coid。
     * 处理规则：允许任意类型、大小上限 102400000 字节、
     * 保存为 32 位随机文件名，并按扩展名归类 material.type；失败 → 308「上传课程资料失败」。
     * 插入 SQL：INSERT INTO material(mid, father, type, size, url, tid, coid, name, download, uploadtime)。
     */
    // 链路：teacher/course.html 的 upload_material()（“上传”按钮 #upload_btn 打开的 #modal-container-upload 弹窗）
    //       → POST /course/material/upload（FormData：file[]、mid、coid）
    //       → 本方法写 material 并落盘 upload/material/{32 位随机名}
    //       → {"code":0,"msg":"ok"}；教师校验 teacherHasMaterial，助教需 p_ma_upload
    @PostMapping(value = "/course/material/upload", produces = "application/json;charset=UTF-8")
    public Map<String, Object> upload(@RequestParam(value = "file[]", required = false) MultipartFile file,
                                      @RequestParam(value = "mid", required = false) String mid,
                                      @RequestParam(value = "coid", required = false) String coid,
                                      HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        // mid/coid 未传时返回 1「缺少参数：mid」/「缺少参数：coid」
        if (mid == null) {
            throw CourseSupport.fail(1, "缺少参数：mid");
        }
        if (coid == null) {
            throw CourseSupport.fail(1, "缺少参数：coid");
        }
        int faMid = Integer.parseInt(mid.trim());
        int coId = Integer.parseInt(coid.trim());

        int tid;
        if (CourseSupport.hasLogin(session, "teacher")) {
            tid = uid;
            support.teacherHasMaterial(tid, faMid);
        } else {
            int taid = uid;
            tid = support.getTidFromTA(taid);
            support.needPermission(taid, "p_ma_upload");
            support.TAHasMaterial(taid, faMid);
        }

        // —— 无文件/超过大小上限均视为上传失败 → 308「上传课程资料失败」 ——
        if (file == null || file.isEmpty() || file.getSize() > MAX_SIZE) {
            throw CourseSupport.fail(308, "上传课程资料失败");
        }
        String originName = file.getOriginalFilename();
        String randomName = SetaUtil.randomKey(32);   // 32 位随机文件名
        Path dir = uploadDir.resolve("material");      // 上传目录 upload/material/
        try (InputStream in = file.getInputStream()) {
            Files.copy(in, dir.resolve(randomName), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw CourseSupport.fail(308, "上传课程资料失败");
        }

        // 插入数据库（字段顺序：mid, father, type, size, url, tid, coid, name, download, uploadtime）
        support.u("INSERT INTO material(mid, father, type, size, url, tid, coid, name, download, uploadtime) "
                        + "VALUES(NULL, ?, ?, ?, ?, ?, ?, ?, 0, ?)", 533,
                faMid, classify(extOf(originName)), (int) file.getSize(), randomName, tid, coId, originName, SetaUtil.now());
        return CourseSupport.ok();
    }

    // ==================== course/material/download ====================

    /**
     * 教师/助教下载资料（GET ?mid=，前端 window.open 调用）。
     * 目录不可下载（311「无法下载整个目录」）；
     * 以 application/octet-stream + attachment 头输出文件（响应头拼写固定为 Accpet-Ranges）。
     */
    // 链路：teacher/course.html 的 select_material(mid)/download_material → window.open 新窗口
    //       → GET /course/material/download?mid=
    //       → 本方法查 material 的 url/name/type，目录（FOLDER/ROOT）返回 JSON 311
    //       → 读取 upload/material/{url} → application/octet-stream + attachment；教师/助教均可
    @GetMapping("/course/material/download")
    public ResponseEntity<?> download(@RequestParam(required = false) Integer mid, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            return jsonResp(CourseSupport.resp(410, "没有登录的教师或助教", ""));
        }
        int uid = CourseSupport.uid(session);
        if (mid == null) {
            return jsonResp(CourseSupport.resp(1, "缺少参数：mid", ""));
        }
        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherHasMaterial(uid, mid);
        } else {
            int taid = uid;
            support.getTidFromTA(taid);              // 先取 tid（此处未再使用）
            support.TAHasMaterial(taid, mid);
        }

        List<Map<String, Object>> rows = support.q(
                "SELECT url, name, type FROM material WHERE mid = ?", 549, mid);
        String url = null;
        String name = null;
        String type = null;
        if (!rows.isEmpty()) {
            url = (String) rows.get(0).get("url");
            Object n = rows.get(0).get("name");
            name = n == null ? null : String.valueOf(n);
            Object t = rows.get(0).get("type");
            type = t == null ? null : String.valueOf(t);
        }
        if ("FOLDER".equalsIgnoreCase(type) || "ROOT".equalsIgnoreCase(type)) {
            return jsonResp(CourseSupport.resp(311, "无法下载整个目录", ""));
        }
        // 文件记录或磁盘文件不存在时返回文本 "Error when creating file, maybe no file selected..."
        if (url == null) {
            return textResp("Error when creating file, maybe no file selected...");
        }
        Path path = uploadDir.resolve("material").resolve(url);
        if (!Files.exists(path)) {
            return textResp("Error when creating file, maybe no file selected...");
        }
        byte[] data;
        try {
            data = Files.readAllBytes(path);
        } catch (IOException e) {
            return textResp("Error when creating file, maybe no file selected...");
        }
        return ResponseEntity.ok()
                .headers(attachmentHeaders(name, data.length))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(data);
    }

    // ==================== course/material/student_download ====================

    /**
     * 学生下载资料（GET ?mid=）：
     * <ul>
     *   <li>未登录（session 无 userID）→ 文本 "fail_no_user"</li>
     *   <li>查无此资料 → 文本 "fail_no_material"；mid 缺失 → "fail_select_error"</li>
     *   <li>下载计数执行 "UPDATE material SET download = <当前行 download> + 1"——该语句【无 WHERE 条件】，
     *       会把 material 表所有行的 download 更新为同一值</li>
     * </ul>
     */
    // 链路：student/Course_main.html 的 download_material(mid) → window.open 新窗口（资料行“下载”）
    //       → GET /course/material/student_download?mid=
    //       → 本方法查 material 并 UPDATE material SET download = ? + 1（无 WHERE，全表同值）
    //       → 输出 upload/material/{url} 文件流；仅校验 session userID，未登录返回文本 fail_no_user
    @GetMapping("/course/material/student_download")
    public ResponseEntity<?> studentDownload(@RequestParam(required = false) Integer mid, HttpSession session) {
        if (session.getAttribute("userID") == null) {
            return textResp("fail_no_user");
        }
        if (mid == null) {
            return textResp("fail_select_error");
        }
        List<Map<String, Object>> rows = support.q("SELECT * FROM material WHERE mid = ?", 549, mid);
        if (rows.isEmpty()) {
            return textResp("fail_no_material");
        }
        Map<String, Object> row = rows.get(0);
        String url = (String) row.get("url");
        Object nameObj = row.get("name");
        String name = nameObj == null ? null : String.valueOf(nameObj);
        // UPDATE material SET download = <当前行 download> + 1（无 WHERE，更新全表）
        support.u("UPDATE material SET download = ? + 1", 531, SetaUtil.getInt(row, "download"));

        if (url == null) {
            return textResp("Error when creating file, maybe no file selected...");
        }
        Path path = uploadDir.resolve("material").resolve(url);
        if (!Files.exists(path)) {
            return textResp("Error when creating file, maybe no file selected...");
        }
        byte[] data;
        try {
            data = Files.readAllBytes(path);
        } catch (IOException e) {
            return textResp("Error when creating file, maybe no file selected...");
        }
        return ResponseEntity.ok()
                .headers(attachmentHeaders(name, data.length))
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(data);
    }

    // ==================== course/material/student_preview ====================

    /**
     * 学生在线预览资料（GET ?mid=）：
     * 先把 upload/material/ 下的随机名文件复制为原文件名（upload/material/{name}），
     * 再以 Content-Type: application/pdf 输出（并附带 filename 响应头）。
     * 登录/参数/查无记录的文本返回与 student_download 一致。
     */
    // 链路：student/Course_main.html 的 material_preview(mid)（仅 type=DOCUMENT 且文件名含 .pdf 时显示“预览”）
    //       → GET /course/material/student_preview?mid=
    //       → 本方法把 upload/material/{url} 复制成 upload/material/{原文件名} 后整体读出
    //       → application/pdf + 响应头 filename；未登录/缺参/查无记录返回文本 fail_no_user 等
    @GetMapping("/course/material/student_preview")
    public ResponseEntity<?> studentPreview(@RequestParam(required = false) Integer mid, HttpSession session) {
        if (session.getAttribute("userID") == null) {
            return textResp("fail_no_user");
        }
        if (mid == null) {
            return textResp("fail_select_error");
        }
        List<Map<String, Object>> rows = support.q("SELECT * FROM material WHERE mid = ?", 549, mid);
        if (rows.isEmpty()) {
            return textResp("fail_no_material");
        }
        Map<String, Object> row = rows.get(0);
        String url = (String) row.get("url");
        Object nameObj = row.get("name");
        String name = nameObj == null ? "" : String.valueOf(nameObj);

        Path dir = uploadDir.resolve("material");
        Path source = url == null ? null : dir.resolve(url);
        Path target = dir.resolve(name);
        if (source != null && Files.exists(source)) {
            try {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                // 复制失败仅告警并继续读取（输出空内容）
            }
        }
        byte[] data = new byte[0];
        try {
            if (Files.exists(target)) {
                data = Files.readAllBytes(target);
            }
        } catch (IOException ignored) {
            // 保持空输出
        }
        return ResponseEntity.ok()
                .header("filename", "../../upload/material/" + name)
                .contentType(MediaType.APPLICATION_PDF)
                .body(data);
    }

    // ==================== course/material/delete ====================

    /**
     * 删除资料/目录（POST JSON {mid}）。
     * 权限：教师任意删除；助教需 p_ma_delete 权限位。
     * SQL："DELETE FROM material WHERE mid = ?"（子目录/文件由外键级联删除）；出错码 531。
     */
    // 链路：teacher/course.html 的 delete_material(mid)（资料表格行内“删除”按钮）
    //       → POST /course/material/delete（JSON {mid}）
    //       → 本方法 DELETE FROM material WHERE mid=?（子文件由外键级联）
    //       → {"code":0,"msg":"ok"}；教师 teacherHasMaterial，助教需 p_ma_delete
    @PostMapping(value = "/course/material/delete", produces = "application/json;charset=UTF-8")
    public Map<String, Object> delete(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "mid");
        int mid = SetaUtil.getInt(obj, "mid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherHasMaterial(uid, mid);
        } else {
            int taid = uid;
            support.getTidFromTA(taid);
            support.needPermission(taid, "p_ma_delete");
            support.TAHasMaterial(taid, mid);
        }
        support.u("DELETE FROM material WHERE mid = ?", 531, mid);
        return CourseSupport.ok();
    }

    // ==================== course/material/rename ====================

    /**
     * 重命名资料/目录（POST JSON {mid, new_name}）。
     * 权限：教师任意；助教需 p_ma_modify 权限位。
     * SQL："UPDATE material SET name = ? WHERE mid = ?"；出错码 534。
     */
    // 链路：teacher/course.html 的 edit_material(mid)（资料行“重命名”按钮 → 改名弹窗）
    //       → POST /course/material/rename（JSON {mid,new_name}）
    //       → 本方法 UPDATE material SET name=? WHERE mid=?
    //       → {"code":0,"msg":"ok"}；教师 teacherHasMaterial，助教需 p_ma_modify
    @PostMapping(value = "/course/material/rename", produces = "application/json;charset=UTF-8")
    public Map<String, Object> rename(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "mid", "new_name");
        int mid = SetaUtil.getInt(obj, "mid");

        if (CourseSupport.hasLogin(session, "teacher")) {
            support.teacherHasMaterial(uid, mid);
        } else {
            int taid = uid;
            support.getTidFromTA(taid);
            support.needPermission(taid, "p_ma_modify");
            support.TAHasMaterial(taid, mid);
        }
        support.u("UPDATE material SET name = ? WHERE mid = ?", 534, SetaUtil.getStr(obj, "new_name"), mid);
        return CourseSupport.ok();
    }

    // ==================== course/material/addFolder ====================

    /**
     * 添加子目录（POST JSON {mid, folder_name, coid}）。
     * 权限：教师需拥有父目录且任课该课程；助教需 p_ma_modify 权限位。
     * SQL："INSERT INTO material(mid, father, type, size, url, coid, name, download, uploadtime, tid)
     * VALUES(NULL, ?, 'FOLDER', 0, NULL, ?, ?, 0, ?, ?)"；出错码 532。
     */
    // 链路：teacher/course.html 的 add_folder_material()（“新建文件夹”按钮 #add_folder_btn 的弹窗）
    //       → POST /course/material/addFolder（JSON {mid,folder_name,coid}）
    //       → 本方法 INSERT material(type='FOLDER', father=mid) 并记录当前 tid
    //       → {"code":0,"msg":"ok"}；教师需 teacherHasMaterial+teacherInCourse，助教需 p_ma_modify
    @PostMapping(value = "/course/material/addFolder", produces = "application/json;charset=UTF-8")
    public Map<String, Object> addFolder(@RequestBody(required = false) String raw, HttpSession session) {
        if (!CourseSupport.hasLogin(session, "teacher") && !CourseSupport.hasLogin(session, "TA")) {
            throw CourseSupport.fail(410, "没有登录的教师或助教");
        }
        int uid = CourseSupport.uid(session);
        Map<String, Object> obj = CourseSupport.jsonBody(raw);
        CourseSupport.requiredParams(obj, "mid", "folder_name", "coid");
        int mid = SetaUtil.getInt(obj, "mid");
        int coid = SetaUtil.getInt(obj, "coid");

        int tid;
        if (CourseSupport.hasLogin(session, "teacher")) {
            tid = uid;
            support.teacherHasMaterial(tid, mid);
            support.teacherInCourse(tid, coid);
        } else {
            int taid = uid;
            tid = support.getTidFromTA(taid);
            support.needPermission(taid, "p_ma_modify");
            // 注意：此处传给 TAInCourse 的是教师 tid（由 getTidFromTA 取得），而非助教 taid
            support.TAInCourse(tid, coid);
            support.TAHasMaterial(taid, mid);
        }
        support.u("INSERT INTO material(mid, father, type, size, url, coid, name, download, uploadtime, tid) "
                        + "VALUES(NULL, ?, ?, 0, NULL, ?, ?, 0, ?, ?)", 532,
                mid, "FOLDER", coid, SetaUtil.getStr(obj, "folder_name"), SetaUtil.now(), tid);
        return CourseSupport.ok();
    }

    // ==================== 内部工具方法 ====================

    /** 取扩展名（按最后一个点号取最后一段），统一转小写；无点号时为整个文件名 */
    private static String extOf(String name) {
        if (name == null) {
            return "";
        }
        int i = name.lastIndexOf('.');
        return (i < 0 ? name : name.substring(i + 1)).toLowerCase();
    }

    /**
     * 扩展名 → material.type 归类，判断链大小写无关
     * （wav 同时出现在音频与视频链，按音频优先）。
     */
    private static String classify(String ext) {
        if (in(ext, "wav", "ape", "mac", "flac", "mp3", "raw", "m4a", "ogg", "mid", "amr", "wma", "voc", "aif")) {
            return "AUDIO";
        }
        if (in(ext, "mpg", "mpeg", "mp4", "avi", "rm", "rmvb", "wmv", "wav", "mov", "swf", "flv", "3gp")) {
            return "VIDEO";
        }
        if (in(ext, "exe", "bat", "com", "apk", "dll", "sys", "jar", "ipa", "sh", "msi")) {
            return "EXE";
        }
        if (in(ext, "rar", "zip", "tar", "gz", "7z", "tgz", "cab", "iso", "arc", "gzip", "bz2", "ace")) {
            return "RAR";
        }
        if (in(ext, "jpg", "jpeg", "bmp", "gif", "png", "jpe", "jfif", "tif", "tiff",
                "ico", "icon", "svg", "eps", "pns", "psd")) {
            return "PICTURE";
        }
        if (in(ext, "doc", "docx", "ppt", "pptx", "pps", "xls", "xlsx", "csv", "txt", "rtf", "pdf", "caj", "md")) {
            return "DOCUMENT";
        }
        return "OTHER";
    }

    private static boolean in(String ext, String... list) {
        for (String s : list) {
            if (s.equals(ext)) {
                return true;
            }
        }
        return false;
    }

    /** 构造下载响应头：Accpet-Ranges（固定拼写）/Accept-Length/Content-Disposition（RFC5987 + ASCII 兜底） */
    private static HttpHeaders attachmentHeaders(String name, int length) {
        HttpHeaders h = new HttpHeaders();
        h.set("Accpet-Ranges", "bytes");
        h.set("Accept-Length", String.valueOf(length));        // 文件大小
        String safe = name == null ? "_" : name;
        String ascii = safe.replaceAll("[^\\x20-\\x7E]", "_").replace("\"", "_");
        String encoded = URLEncoder.encode(safe, StandardCharsets.UTF_8).replace("+", "%20");
        h.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + ascii + "\"; filename*=UTF-8''" + encoded);
        return h;
    }

    /** JSON 响应（用于 ResponseEntity<?> 返回值的方法内部） */
    private static ResponseEntity<Object> jsonResp(Map<String, Object> map) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(map);
    }

    /** 纯文本响应 */
    private static ResponseEntity<String> textResp(String body) {
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
                .body(body);
    }
}
