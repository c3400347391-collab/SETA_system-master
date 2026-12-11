package com.seta.timetable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * 可一键对接的学校 / 教务系统清单。
 *
 * <p>目前只收录「包头师范学院」的正方教务系统（jwglxt）。其它学校选择「手动录入」，
 * 走页面填写或导入 CSV / Excel。</p>
 *
 * <p>每个学校给出三个地址：</p>
 * <ul>
 *   <li>{@code login}：教务系统登录页；</li>
 *   <li>{@code portal}：登录后学生课表页面（学生可在此确认课表是否正确）；</li>
 *   <li>{@code api}：课表查询接口（前端脚本同源调用，避免跨域）。</li>
 * </ul>
 *
 * <p><b>接口链路总览（本类不暴露 URL，只提供学校配置）：</b></p>
 * <ul>
 *   <li>static/js/timetable.js 的 openSchoolModal() → GET /timetable/schools
 *       → TimetableController#schools → 本类 {@link #list()}（btsfxy 包头师范学院正方教务系统 + manual 手动录入）</li>
 *   <li>static/js/timetable.js 的 saveSchool() → POST /timetable/school
 *       → TimetableController#school → 本类 {@link #find(String)} 校验 key → 写 timetable_setting.school_key</li>
 *   <li>GET /timetable/sync-token 取本校 api 地址；POST /timetable/sync-login 用 base 登录
 *       ——都由 {@link #find(String)} 提供；本类只读内存清单，不访问数据库</li>
 * </ul>
 */
@Component
public class SchoolRegistry {

    /** 包头师范学院 · 正方教务系统 */
    private static final String ZF_BASE = "http://222.74.42.218/jwglxt";

    // 被 TimetableController#schools 与 schoolOf() 调用：每次按当前配置重建学校清单（不缓存、不查库）
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> schools = new ArrayList<>();

        Map<String, Object> btsfxy = new LinkedHashMap<>();
        btsfxy.put("key", "btsfxy");
        btsfxy.put("name", "包头师范学院");
        btsfxy.put("system", "zfsoft");
        btsfxy.put("system_name", "正方教务系统");
        btsfxy.put("base", ZF_BASE);
        btsfxy.put("login", ZF_BASE + "/xtgl/login_slogin.html");
        btsfxy.put("portal", ZF_BASE + "/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default");
        btsfxy.put("api", ZF_BASE + "/kbcx/xskbcx_cxXsKb.html?gnmkdm=N2151");
        btsfxy.put("teacher_api", ZF_BASE + "/kbcx/jskbcx_cxJsKb.html?gnmkdm=N2151");
        btsfxy.put("sync", true);
        schools.add(btsfxy);

        Map<String, Object> manual = new LinkedHashMap<>();
        manual.put("key", "manual");
        manual.put("name", "其他学校（手动录入 / 导入文件）");
        manual.put("system", "manual");
        manual.put("system_name", "手动");
        manual.put("sync", false);
        schools.add(manual);

        return schools;
    }

    // 被 ensureSchool()/schoolOf()/school()/syncToken()/syncByLogin() 调用：按 key 在 list() 中查找，找不到返回 null
    public Map<String, Object> find(String key) {
        for (Map<String, Object> school : list()) {
            if (school.get("key").equals(key)) {
                return school;
            }
        }
        return null;
    }
}