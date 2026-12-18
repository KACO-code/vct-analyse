# VCT 赛事分析

使用 2024–2026 年 VCT 发布快照。Compose 启动 MySQL、Spring Boot 和 Vue/Nginx。

## 本地启动

先启动 Docker Desktop。首次运行时，在项目目录复制 `.env.example` 为 `.env`，填写两个不同的本地数据库密码。项目已包含默认快照 `data/vm_input/vct_course_mysql8.sql`，也可以通过 `VCT_SNAPSHOT_SQL` 指向其他位置。不要提交 `.env` 或模型 API key。

```powershell
docker-compose up -d --build --wait
docker-compose ps
```

浏览器打开 [总览](http://localhost:8088/)、[赛事](http://localhost:8088/events) 或 [选手](http://localhost:8088/players)。Web 端口可通过 `VCT_WEB_PORT` 修改。

- `GET /api/health` 查询当前快照。
- `GET /api/events?season=2026&region=China` 按赛季、赛区与名称筛选赛事。
- [2026 伦敦大师赛](http://localhost:8088/events/2765) 查看赛程、参赛战队和比赛详情。
- [地图特工分析示例](http://localhost:8088/agents?eventId=2765&map=Lotus&agent=omen) 查看幽影登场率、版本趋势及逐图证据。
- [战队中心](http://localhost:8088/teams) 查看系列赛胜负、地图胜率及阵容。
- `GET /api/players?season=2026&q=aspas&page=1` 按赛季和选手昵称搜索，返回总数和分页记录。
- `sucai/teams`、`sucai/events` 和 `sucai/regions` 分别保存按战队 ID、赛事 ID 和赛区代码索引的 Logo。素材来源和采集日期见 `sucai/manifest.json`。
- [赛事网络](http://localhost:8088/graph?eventId=2765&season=2026) 从伦敦大师赛探索参赛战队、系列赛、地图与出场选手。
- [选手网络](http://localhost:8088/graph?view=players&season=2026&playerId=9801) 查看 f0rsakeN 的参赛赛事、代表战队和最近系列赛。
- `GET /api/graph?type=event&id=2765` 返回起点及其直接关系。赛区查询传入 `type=region`、赛区代码和赛季。地图查询同时传入地图 ID 与系列赛 `matchId`。
- [问数](http://localhost:8088/assistant?season=2026&eventId=2765) 支持赛事概览、同赛事选手对比、特工登场率和战队战绩。每条结果附统计条件、样本量、快照版本和证据链接。
- KACO 桌宠会根据问题组合查询赛事、选手、交手记录、逐图数据和特工登场率，并参考最近五轮对话。可以问「康康和 Meteor 在曼谷大师赛打得有什么区别？」再问「那他们交手时，康康哪张图的 ACS 最高？」。回答可附选手、战队、比赛和逐图证据链接。查询快照缺少的奖项等资料时，KACO 可以检索 Riot 官方新闻并附来源。
- [分析记录](http://localhost:8088/records) 保存在当前浏览器。打开记录可恢复原有查询条件和保存时的结果。
- [数据说明](http://localhost:8088/quality) 按赛季及赛事查看版本、回合明细和经济数据的缺失情况。

问数默认使用本地快照。启用模型解读时，在本机 `.env` 填写 `VCT_ASSISTANT_ENDPOINT`（HTTPS Chat Completions 完整地址）、`VCT_ASSISTANT_KEY` 和 `VCT_ASSISTANT_MODEL`，然后运行 `docker-compose up -d --wait`。在问数页面勾选「请求模型解读」后，后端仅发送已计算的统计结论与口径。服务不可用时，页面仍可显示本地快照结果。

KACO 复用上述模型配置，智能体模式要求服务支持 Chat Completions 工具调用。服务不可用时，KACO 会切换到基础快照查询并提示重试。

`docker-compose down` 停止项目服务并保留数据库命名卷。初始化 SQL 仅在空卷时执行。快照和数据库已初始化后，请保留第一次启动使用的密码。Windows 的 MySQL 服务使用自己的数据目录和端口。

完整范围与后续阶段见 [系统设计方案](系统设计方案.md)。
