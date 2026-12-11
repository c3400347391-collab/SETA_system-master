# 量规化作业评价与能力画像（增量创新模块）

> 本模块是在原有系统 1:1 Java 移植版之上**新增**的能力，不修改任何既有 ``端点的 URL、参数与返回结构；
> 老页面、老接口、老数据表保持原样，新表通过 `extra-schema.sql` 幂等补建。

## 1. 为什么做这个

依据《软件工程教学辅助系统调研问卷》（82 题，有效样本 6 份：学生 5、教师 1）中相互印证的一组诉求：

| 题号 | 诉求 | 占比 |
|---|---|---|
| 13 | 查看批改结果希望看到「分项得分」 | 80% |
| 56 | 学生查看批改结果应展示评分量规明细、说明扣分依据 | 83.3% |
| 59 | 需要可视化评分量规（预设评分点 + 每档分值说明） | 100% |
| 61 | 需要基于分项得分生成个人能力雷达图 | 83.3% |
| 62 | 希望看到历次成绩趋势 | 83.3% |
| 58 | 量规统计用于「全班平均分」「定位班级共性薄弱项」 | 66.7% |
| 52 | 作业相似度检测「有必要」 | 100% |

老系统的 `hw_result` 只有一个 `score int` + `comment varchar(200)`，无法承载「分项证据」。
本模块把一次作业的评价拆成 **量规（评分维度 + 档位说明 + 权重）**，逐项打分后自动折算总分，
并在同一份数据上派生 **能力雷达图、班级薄弱项、小组对比、历次趋势**。

选择它作为第一优先创新点的原因：需求覆盖最广、与现有数据模型耦合最低、纯 Java 实现无外部依赖、
演示链路完整且结果确定（不像查重存在误报率争议）。

## 2. 功能清单

- **量规设计**：一次作业一套量规，5–8 个评分维度，每个维度可设满分、权重、任意档位（名称/建议分/说明）。
- **内置模板**：软件工程报告、课程项目代码、项目答辩三套模板，一键套用后仍可编辑。
- **逐项评分**：点击档位快捷给分，可微调分数并写「扣分说明」；实时显示「已评 n/m，折算总分」。
- **发布成绩**：只有全部分项评分完成才允许发布，折算总分写回 `hw_result.score` 并置 `ifcorrected=1`；
  未完成的学生会在发布结果中列为 skipped，并给出原因。
- **学生端**：总分/得分率、逐项得分与档位说明、个人 vs 班级平均雷达图、历次作业得分率趋势、总评语。
- **教师分析**：各维度平均得分率、成绩分布、薄弱评分点 Top3、小组平均分对比、同一教学班历次趋势。
- **小组作业**：沿用老系统「组长提交、组员共享」的语义，组员可查看组长那份评分（标记 shared）。

## 3. 数据模型（新增 3 张表）

```sql
rubric(rid, hid UNIQUE, name, total_score, description, created_by, created_at, updated_at)
rubric_item(item_id, rid, name, max_score, weight, levels_json, sort_no)
hw_score_item(rid, item_id, score, level_label, comment, updated_at)   -- 主键 (rid, item_id)
```

- `rubric.hid` 外键 → `homework.hid`，级联删除；
- `rubric_item.rid` 外键 → `rubric.rid`；
- `hw_score_item.rid` 外键 → `hw_result.rid`，`item_id` 外键 → `rubric_item.item_id`，均级联删除；
- `levels_json` 形如：
  ```json
  [{"label":"优秀","score":19,"desc":"完整覆盖要求"},
   {"label":"合格","score":13,"desc":"达到最低要求"}]
  ```

建表语句已追加到 `src/main/resources/sql/extra-schema.sql`，应用启动时（`spring.sql.init.mode=always`）幂等执行。

## 4. 接口

教师/助教（权限顺序：登录 → 作业归属 → 助教权限位）：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/rubric/teacher/detail?hid=` | 作业信息 + 量规 + 分项 + 提交统计 |
| POST | `/rubric/teacher/save` | 新建/更新量规（助教需 `p_hw_modify`） |
| POST | `/rubric/teacher/delete` | 删除量规（级联删除分项与评分） |
| GET | `/rubric/teacher/students?hid=` | 学生提交列表、评分进度、折算总分 |
| GET | `/rubric/teacher/scores?rid=` | 单条提交的分项回显 + 总评语 |
| POST | `/rubric/teacher/score` | 保存分项评分，返回折算总分与完成度 |
| POST | `/rubric/teacher/publish` | 发布成绩（可传 `rids` 只发布指定学生） |
| GET | `/rubric/teacher/analysis?hid=` | 分项统计 / 分布 / 小组 / 趋势 |

学生端：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/rubric/student/detail?hid=` | 本人（或小组）评分明细、雷达、趋势、评语 |

返回结构统一为 `{"code":0,"msg":"ok","body":...}`；错误码沿用教师模块风格，新增：
`600 记录/量规不存在`、`601 参数错误`、`602 评分项不存在`、`603 分数越界`、`605 数据库错误`、`606 不在教学班`。

## 5. 折算规则

```
rate_i     = clamp(score_i, 0, max_i) / max_i
weighted   = Σ(rate_i × weight_i) / Σ(weight_i)
折算总分    = round(weighted × total_score)
```

- 未评分的分项按 0 计入，因此教师端看到的是「当前预估分」；
- 只有 `scored == total_items` 时才允许发布；
- 发布只写 `hw_result.score` 与 `ifcorrected`，不改变 `hw_result.type/url/uploadtime`。

## 6. 页面入口

- 教师/助教：`/teacher/rubric.html`（教师中心导航新增「量规评价」入口）
- 学生：`/student/Homework_result.html?hid=4`（作业详情页批改后出现「查看评分量规与能力画像」按钮）

页面使用本地 jQuery / Bootstrap / 自研 `seta-chart.js`（纯 Canvas 雷达图、折线图、柱状图），
不依赖任何外部 CDN，断网也能正常展示。

## 7. 与既有系统的兼容性

- 未改动 `HomeworkResultController`、学生提交接口、CSV 导入导出、ZIP 下载等任何既有端点；
- 未改动 `hw_result`、`homework` 等既有表结构（只新增表）；
- 学生页仅在「已批改」时多一个链接，原有提交/查看逻辑不变；
- 教师中心仅多一个导航项；
- 老数据没有量规时，所有老页面行为与之前完全一致。

## 8. 验证记录（2026-11-14，本机 MySQL 8.0）

- `mvn -DskipTests package` 通过（JDK 25 编译，release 17），应用启动成功；
- 教师登录 → 保存 5 维量规 → 逐项打分 18/25/15/12/13（权重 1/2/1/1/1）→ 折算 **83** 分 → 发布成功；
- `hw_result.rid=7` 变为 `score=83, ifcorrected=1`，老接口 `result/list` 同步显示 `checked=true, score=83`；
- 未完成评分的学生发布时被跳过，返回「评分未完成（0/5）」；
- 小组作业（hid=5）给组长提交打分 85 分并发布，组员登录后 `shared=true`、可看到同一份分项；
- 学生不在教学班时返回 606；未登录返回 410；非任课教师返回 13；
- `analysis` 返回维度均分、薄弱项（测试与质量 75%）、成绩分布、小组对比、趋势；
- 新页面 `/teacher/rubric.html`、`/student/Homework_result.html` 与 JS 资源均 200；`node --check` 通过。

## 9. 已知限制 / 后续可做

- 量规只支持「一次作业一套」，不支持跨作业复用模板库（模板目前内置 3 套）；
- 未做评分修改留痕（可作为下一步「审计日志」创新点）；
- 未做作业相似度检测（问卷第 52 题需求强，但需处理 docx/pdf/zip 解析与误报，建议作为第二创新点）；
- 未做截止提醒/未交名单/一键催交（工程补全项，不是创新点）；
- 雷达图维度建议 3–8 个，超过 8 个时标签会拥挤。
