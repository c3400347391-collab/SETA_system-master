package com.seta.common;

import com.seta.util.SetaUtil;
import jakarta.servlet.http.HttpSession;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 站内消息模块 —— 私信列表、详情、删除、发送与收件人校验接口（common/messageManagement 路径族）。
 *
 * <p>前端页面：static/common/messageManagement/message_manage.html（列表/删除/查看入口）、
 * check_message.html（查看单条）、forward_message.html（回复/转发/发送）。
 * 消息人类型约定（fromtype/totype）：0=学生 1=教师 2=助教；
 * 登录 session 的 userType ∈ student/teacher/TA（login 约定），switchToId 中
 * 非 student/teacher 一律归为 2，TA 自然落入助教。</p>
 *
 * <p><b>接口链路总览：</b></p>
 * <ul>
 *   <li>私信列表页 static/common/messageManagement/message_manage.html（收件箱/已发送标签页，
 *       打开即 refreshList()）→ POST /common/messageManagement/find_message
 *       → {@link #findMessage(String, HttpSession)} → message + 对方姓名表（student_info/teacher/ta_info）
 *       → 裸 JSON 数组[{mid,number,name,title,date,ifread}] → 渲染 #receiveTable / #sendTable</li>
 *   <li>列表页“查看”按钮、以及独立详情页 check_message.html（window.open 打开）
 *       → POST /common/messageManagement/display_message → {@link #displayMessage(String)}
 *       → message（收件箱方向顺带置 ifread=1）+ 对方 name/username
 *       → JSON{mid,content,name,title,date,tfid,tftype,username}</li>
 *   <li>列表页/详情页的“删除”按钮 → POST /common/messageManagement/delete_message
 *       → {@link #deleteMessage(String)} → DELETE FROM message → {code:200|1,message}</li>
 *   <li>发送入口 forward_message.html（回复/转发/新发）与列表页“发送新消息”弹窗 msg_send_btn()
 *       → POST /common/messageManagement/forward_message → {@link #forwardMessage(String, HttpSession)}
 *       → INSERT message（回复时带 refer_mid）→ {code:200,result:"发送成功！"}</li>
 *   <li>两处收件人输入框实时校验（forward_message.html 的 checkToUser()、
 *       列表页的 check_to_user()）→ POST /common/messageManagement/search_name
 *       → {@link #searchName(String)} → {code:200,name} / {code:1,name:""}</li>
 *   <li>forward_message.html?action=response 初始化时反查对方账号 → POST /common/messageManagement/search_username
 *       → {@link #searchUsername(String)} → {code:200,username} / {code:1,username:"错误的用户id"}</li>
 * </ul>
 *
 * <p><b>涉及数据表：</b>message（fromid/toid/fromtype/totype/mdate/title/content/ifread/refer_mid）；
 * 反查姓名与账号：student、student_info、teacher、ta_assist、ta_info。
 * 系统提醒（作业截止等）由后台以 fromid=NULL 写入 message，列表与详情统一显示为“系统通知”。</p>
 */
@RestController
public class MessageManagementController {

    private final JdbcTemplate jdbc;

    public MessageManagementController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static String s(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 消息人类型转换：student→0，teacher→1，其余→2 */
    private static int switchToId(String type) {
        if ("student".equals(type)) {
            return 0;
        }
        if ("teacher".equals(type)) {
            return 1;
        }
        return 2;
    }

    /** 按消息人类型(0学生/1教师/2助教)拼 name 查询语句 */
    private String nameSqlByType(int type) {
        if (type == 0) {
            return "SELECT name FROM student_info WHERE sid=";
        }
        if (type == 1) {
            return "SELECT name FROM teacher WHERE tid=";
        }
        return "SELECT name FROM ta_info WHERE taid=";
    }

    /**
     * 私信列表查询（POST /common/messageManagement/find_message）。
     * 输入 {type}（"send"=已发送 / "receive"=收件箱），id 取 session("userID")。
     * send 查 message WHERE fromid=?（列 mid,toid,totype,...），
     * receive 查 WHERE toid=?（列 mid,fromid,fromtype,...）。
     * 返回裸 JSON 数组（无 code 键），每行键序：
     * mid, number(从1递增的序号), name(对方姓名), title, date(mdate), ifread。
     * ifread 为 bit(1)，返回 Boolean（前端 data[i].ifread==0 宽松相等兼容，规范允许）。
     */
    // 链路：message_manage.html 的 displayList(type)（#receivedSection / #sendedSection 点击，页面加载默认 receive）
    //       → POST /common/messageManagement/find_message（JSON: {type:"send"|"receive"}）
    //       → 本方法按 session(userID) 查 message（send 比 fromid、receive 比 toid），再逐条按对方类型查姓名
    //       → 裸 JSON 数组[{mid,number,name,title,date,ifread}]；fromid 为 NULL 的系统提醒 → name="系统通知"；无角色校验
    @PostMapping(value = "/common/messageManagement/find_message", produces = "application/json;charset=UTF-8")
    public List<Map<String, Object>> findMessage(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        int id = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (id <= 0) {
            return new java.util.ArrayList<>();
        };
        String type = SetaUtil.getStr(json, "type");

        boolean send = "send".equals(type);
        String sql = send
                ? "SELECT mid, toid, totype, mdate, title, ifread FROM message WHERE fromid=?"
                : "SELECT mid, fromid, fromtype, mdate, title, ifread FROM message WHERE toid=?";

        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        List<Map<String, Object>> result = new ArrayList<>();
        int num = 1;
        for (Map<String, Object> row : rows) {
            // 系统提醒（作业截止提醒）的 fromid 为 NULL，不能直接强转 Number
            Object otherIdObj = row.get(send ? "toid" : "fromid");
            Object otherTypeObj = row.get(send ? "totype" : "fromtype");
            int otherId = otherIdObj instanceof Number n ? n.intValue() : 0;
            int otherType = otherTypeObj instanceof Number n2 ? n2.intValue() : 1;

            // 再按对方类型查其姓名（student_info/teacher/ta_info）
            String name = "";
            if (otherId > 0) {
                List<Map<String, Object>> nameRows =
                        jdbc.queryForList(nameSqlByType(otherType) + "?", otherId);
                name = nameRows.isEmpty() ? "" : s(nameRows.get(0).get("name"));
            }
            if (name.isEmpty()) {
                // 系统自动发送（fromid=0/NULL）时显示为「系统通知」
                name = "系统通知";
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("mid", ((Number) row.get("mid")).intValue());
            item.put("number", num++);
            item.put("name", name);
            item.put("title", s(row.get("title")));
            item.put("date", row.get("mdate"));
            item.put("ifread", row.get("ifread"));
            result.add(item);
        }
        return result;
    }

    /**
     * 私信详情查询（POST /common/messageManagement/display_message）。
     * 输入 {mid, type}。receive 查 fromid/fromtype，send 查 toid/totype（别名 tfid/tftype）。
     * receive 方向查到后 UPDATE message SET ifread=1（标记已读）。
     * 再分别按 tftype 查对方 name（student_info/teacher/ta_info）与 username
     * （student/teacher/ta_assist）。
     * 返回键序：mid, content, name, title, date, tfid, tftype, username。
     * 查无此消息时返回 null（空响应体）。
     */
    // 链路：message_manage.html 列表“查看”按钮 → checkMessage(mid,type) 填充 #msg-view-* 弹窗；
    //       check_message.html?mid=&type= 单独打开详情页时 $(document).ready 也调本端点
    //       → POST /common/messageManagement/display_message（JSON: {mid,type}）
    //       → 查 message 单条；receive 方向同时 UPDATE message SET ifread=1（标记已读）
    //       → JSON{mid,content,name,title,date,tfid,tftype,username}，name 取不到（fromid NULL）时为“系统通知”；无角色校验
    @PostMapping(value = "/common/messageManagement/display_message", produces = "application/json;charset=UTF-8")
    public Map<String, Object> displayMessage(@RequestBody String raw) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        int mid = SetaUtil.getInt(json, "mid");
        String type = SetaUtil.getStr(json, "type");

        boolean receive = "receive".equals(type);
        String sql = receive
                ? "SELECT title,mdate,content,fromid,fromtype, ifread FROM message WHERE mid=?"
                : "SELECT title,mdate,content,toid, totype, ifread FROM message WHERE mid=?";

        List<Map<String, Object>> rows = jdbc.queryForList(sql, mid);
        if (rows.isEmpty()) {
            return null; // 查无此消息，返回空响应体
        }
        Map<String, Object> row = rows.get(0);
        Object tfidObj = row.get(receive ? "fromid" : "toid");
        Object tftypeObj = row.get(receive ? "fromtype" : "totype");
        int tfid = tfidObj instanceof Number n ? n.intValue() : 0;
        int tftype = tftypeObj instanceof Number n2 ? n2.intValue() : 1;

        if (receive) {
            // 标记已读（参数化）：UPDATE message SET ifread=1 WHERE mid=?
            jdbc.update("UPDATE message SET ifread=1 WHERE mid=?", mid);
        }

        String name = "系统通知";
        String username = "";
        if (tfid > 0) {
            String nameSql = switch (tftype) {
                case 0 -> "SELECT name FROM student_info WHERE sid=?";
                case 1 -> "SELECT name FROM teacher WHERE tid=?";
                default -> "SELECT name FROM ta_info WHERE taid=?";
            };
            List<Map<String, Object>> nameRows = jdbc.queryForList(nameSql, tfid);
            name = nameRows.isEmpty() ? "" : s(nameRows.get(0).get("name"));

            String usernameSql = switch (tftype) {
                case 0 -> "SELECT username FROM student WHERE sid=?";
                case 1 -> "SELECT username FROM teacher WHERE tid=?";
                default -> "SELECT username FROM ta_assist WHERE taid=?";
            };
            List<Map<String, Object>> usernameRows = jdbc.queryForList(usernameSql, tfid);
            username = usernameRows.isEmpty() ? "" : s(usernameRows.get(0).get("username"));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("mid", mid);
        result.put("content", s(row.get("content")));
        result.put("name", name);
        result.put("title", s(row.get("title")));
        result.put("date", row.get("mdate"));
        result.put("tfid", tfid);
        result.put("tftype", tftype);
        result.put("username", username);
        return result;
    }

    /**
     * 私信删除（POST /common/messageManagement/delete_message）。
     * 输入 {mid}；DELETE FROM message WHERE mid=?。
     * 成功 {"code":200,"message":"删除成功。"}；失败 {"code":1,"message":"删除失败。"}。
     */
    // 链路：message_manage.html 行内“删除”按钮 → addDeleteEvent → deleteMessage(mid)，成功后在原页刷新列表；
    //       check_message.html 详情页“删除”按钮 #delete → 确认后 window.close()
    //       → POST /common/messageManagement/delete_message（JSON: {mid}）
    //       → DELETE FROM message WHERE mid=?（不校验 message 归属人，任何登录者可删任意 mid）
    //       → {code:200,message:"删除成功。"} / {code:1,message:"删除失败。"}；无角色校验
    @PostMapping(value = "/common/messageManagement/delete_message", produces = "application/json;charset=UTF-8")
    public Map<String, Object> deleteMessage(@RequestBody String raw) {
        int mid = SetaUtil.getInt(SetaUtil.parseJson(raw), "mid");
        try {
            jdbc.update("DELETE FROM message WHERE mid=?", mid);
            return SetaUtil.json("code", 200, "message", "删除成功。");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "message", "删除失败。");
        }
    }

    /**
     * 私信发送（POST /common/messageManagement/forward_message，回复/转发/新发共用）
     * 输入 {content,title,touser,toid,totype,fid}：
     * - totype ∈ student/teacher/ta_assist → switchToId 转 0/1/2；
     * - fromtype 由 session("userType") 转换，fromid=session("userID")；
     * - 按 totype+username 查收件人 id（查不到时 toid=null，即插入 NULL）；
     * - fid==-1 为新发消息（不写 refer_mid），否则 fid 作为 refer_mid 插入（回复/转发链）；
     * - mdate 用 SetaUtil.now() 写入当前时间（MySQL datetime 存为四位年）。
     * 返回 {"code":200,"result":"发送成功！"} / {"code":1,"result":"发送失败！"}（键为 result 非 message）。
     */
    // 链路：① forward_message.html?action=response|forward 的“发送”按钮 → forward_message()（fid=原 mid 或 -1）；
    //       ② message_manage.html“发送新消息”弹窗 #modal-container-message 的“发送”按钮 → msg_send_btn()（fid 恒 -1）
    //       → POST /common/messageManagement/forward_message（JSON: content,title,touser,toid,totype,fid）
    //       → 按 totype+username 查收件人 id → INSERT message（fromid/toid 取 session；fid!=-1 时写 refer_mid 作回复链）
    //       → {code:200,result:"发送成功！"} / {code:1,result:"发送失败！"}（键名是 result）；权限：需登录（userID>0）
    @PostMapping(value = "/common/messageManagement/forward_message", produces = "application/json;charset=UTF-8")
    public Map<String, Object> forwardMessage(@RequestBody String raw, HttpSession session) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String content = SetaUtil.getStr(json, "content");
        String title = SetaUtil.getStr(json, "title");
        String touser = SetaUtil.getStr(json, "touser");
        int fid = SetaUtil.getInt(json, "fid");
        int totype = switchToId(SetaUtil.getStr(json, "totype"));
        int fromtype = switchToId(s(session.getAttribute("userType")));
        int fromid = SetaUtil.sessionInt(session.getAttribute("userID"));
        if (fromid <= 0) {
            return SetaUtil.json("code", 1, "result", "未登录。");
        };

        Integer toid = null;
        switch (totype) {
            case 0 -> {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT sid FROM student WHERE username=?", touser);
                if (!rows.isEmpty()) {
                    toid = ((Number) rows.get(0).get("sid")).intValue();
                }
            }
            case 1 -> {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT tid FROM teacher WHERE username=?", touser);
                if (!rows.isEmpty()) {
                    toid = ((Number) rows.get(0).get("tid")).intValue();
                }
            }
            default -> {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT taid FROM ta_assist WHERE username=?", touser);
                if (!rows.isEmpty()) {
                    toid = ((Number) rows.get(0).get("taid")).intValue();
                }
            }
        }

        try {
            if (fid == -1) {
                jdbc.update("INSERT INTO message (`fromid`,`toid`,`fromtype`,`totype`,`mdate`, `content`, `title`, `ifread`) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, b'0')",
                        fromid, toid, fromtype, totype, SetaUtil.now(), content, title);
            } else {
                jdbc.update("INSERT INTO message (`refer_mid`,`fromid`,`toid`,`fromtype`,`totype`,`mdate`, `content`, `title`, `ifread`) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, b'0')",
                        fid, fromid, toid, fromtype, totype, SetaUtil.now(), content, title);
            }
            return SetaUtil.json("code", 200, "result", "发送成功！");
        } catch (Exception e) {
            return SetaUtil.json("code", 1, "result", "发送失败！");
        }
    }

    /**
     * 收件人校验（POST /common/messageManagement/search_name）：按用户名校验收件人并回显姓名
     * 输入 {touser, totype}（student/teacher/ta_assist）。
     * 先查登录表得 id，再查对应信息表 name。
     * 返回 {"code":200,"name":".."} / {"code":1,"name":""}。
     */
    // 链路：forward_message.html 的 #touser 输入/身份下拉 change → checkToUser()；
    //       message_manage.html 发送弹窗 #touser 输入 oninput / 身份单选 onclick → check_to_user()
    //       → POST /common/messageManagement/search_name（JSON: touser,totype）
    //       → 先查账号表 student/teacher/ta_assist 得 id，再查 student_info/teacher/ta_info 的 name
    //       → {code:200,name:"张三"}（页面显示“消息将发送给…”建立 to_en）/ {code:1,name:""}（显示“无效收件人”）；无角色校验
    @PostMapping(value = "/common/messageManagement/search_name", produces = "application/json;charset=UTF-8")
    public Map<String, Object> searchName(@RequestBody String raw) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        String touser = SetaUtil.getStr(json, "touser");
        int type = switchToId(SetaUtil.getStr(json, "totype"));

        Integer toid = null;
        String nameSql;
        switch (type) {
            case 0 -> {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT sid FROM student WHERE username=?", touser);
                if (!rows.isEmpty()) {
                    toid = ((Number) rows.get(0).get("sid")).intValue();
                }
                nameSql = "SELECT name FROM student_info WHERE sid=?";
            }
            case 1 -> {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT tid FROM teacher WHERE username=?", touser);
                if (!rows.isEmpty()) {
                    toid = ((Number) rows.get(0).get("tid")).intValue();
                }
                nameSql = "SELECT name FROM teacher WHERE tid=?";
            }
            default -> {
                List<Map<String, Object>> rows =
                        jdbc.queryForList("SELECT taid FROM ta_assist WHERE username=?", touser);
                if (!rows.isEmpty()) {
                    toid = ((Number) rows.get(0).get("taid")).intValue();
                }
                nameSql = "SELECT name FROM ta_info WHERE taid=?";
            }
        }

        if (toid != null) {
            List<Map<String, Object>> rows = jdbc.queryForList(nameSql, toid);
            if (!rows.isEmpty()) {
                return SetaUtil.json("code", 200, "name", s(rows.get(0).get("name")));
            }
        }
        return SetaUtil.json("code", 1, "name", "");
    }

    /**
     * 按 id 反查用户名（POST /common/messageManagement/search_username，回复时回填收件人）
     * 输入 {toid, totype}（数字 0/1/2，前端从 URL 参数取来可能为字符串，getInt 兼容）。
     * 返回 {"code":200,"username":".."} / 失败 {"code":1,"username":"错误的用户id"}
     * （失败分支的键名仍是 username、值为文案）。
     */
    // 链路：check_message.html 点“回复”→ window.open("forward_message.html?action=response&toid=&tftype=...")
    //       → forward_message.html 的 init() 拿 URL 里的 toid/tftype
    //       → POST /common/messageManagement/search_username（JSON: {toid,totype}）
    //       → 按 0/1/2 查 student.sid / teacher.tid / ta_assist.taid 的 username
    //       → {code:200,username:"s1001"} 回填 #touser；{code:1,username:"错误的用户id"} → 页面 alert；无角色校验
    @PostMapping(value = "/common/messageManagement/search_username", produces = "application/json;charset=UTF-8")
    public Map<String, Object> searchUsername(@RequestBody String raw) {
        Map<String, Object> json = SetaUtil.parseJson(raw);
        int toid = SetaUtil.getInt(json, "toid");
        int type = SetaUtil.getInt(json, "totype");

        String sql = switch (type) {
            case 0 -> "SELECT username FROM student WHERE sid=?";
            case 1 -> "SELECT username FROM teacher WHERE tid=?";
            default -> "SELECT username FROM ta_assist WHERE taid=?";
        };
        List<Map<String, Object>> rows = jdbc.queryForList(sql, toid);
        if (!rows.isEmpty()) {
            return SetaUtil.json("code", 200, "username", s(rows.get(0).get("username")));
        }
        return SetaUtil.json("code", 1, "username", "错误的用户id");
    }
}
