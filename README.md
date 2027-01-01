# Astra-Ultra

事件协同办公应用。查看 [交接摘要与验收门禁](docs/acceptance-gates.md#9-基线核验记录)、[P0 归档](docs/archive/p0/README.md)、[并行开发指南](docs/parallel-development.md) 和 [GitHub 协作流程](docs/github-mcp-workflow.md)。

界面改版：[双栏界面静态稿](prototype/双栏界面静态稿.html)（下载后用浏览器离线打开） · [8 张图的适用范围](docs/prototype-inventory.md)。

## 启动四服务

在仓库根目录使用 Docker Engine（Linux 容器）、支持 `--wait` 的 Compose v2、Python 3、JDK 17 和 Maven 3.9+。后端镜像只复制宿主机打包生成的 JAR，启动 Compose 前需先在 `backend/` 执行 `mvn -B -DskipTests package`（合并门禁仍按下方 PR 验收执行完整 `verify`）。下面以 PowerShell 为例。首次在独立开发目录生成随机凭据，已有 `.env` 时保留原文件，跳过第一行。也可复制 [.env.example](.env.example) 并自行填写独立密钥。LLM 加密密钥是 32 字节随机值的 Base64 编码。

```powershell
Set-Location backend
mvn -B -DskipTests package
Set-Location ..
python scripts/init-env.py
docker compose config --quiet
docker compose up -d --build --wait --wait-timeout 240
docker compose ps
docker compose exec -T frontend nginx -t
docker compose exec -T backend curl -fsS http://127.0.0.1:8080/actuator/health
```

预期 mysql、redis、backend、frontend 全部 healthy，`db-seed` 为 `Exited (0)`（样例数据导入完成或检测到已有数据后跳过），内部健康检查为 `{"status":"UP"}`。首次启动在 Flyway 建表完成后自动导入 [样例数据](database/README.md)，`ASTRA_SEED_SAMPLE=false` 可关闭。浏览器访问 [登录入口](http://127.0.0.1:8080/login) 并刷新，端口由 `ASTRA_HTTP_PORT` 指定（样例账号 `U011`/`SA01`，默认密码 `Astra@2026`）。Nginx 对外隐藏 Actuator，匿名访问受保护 API 返回 401。上游服务重建且地址变化时，重新加载 Nginx。

- 默认只绑定回环地址。不要提交或输出 `.env`、完整 Compose 展开配置或访问令牌。系统同名变量优先，首次建库后更换密码需要同步更新库内账号。不要用重建卷处理密码不匹配。
- Flyway 管理空库。Compose 默认的 `db-seed` 一次性服务仅用于本地演示/测试：在 Flyway 后导入样例数据，检测到 `iam_user` 已有数据则跳过；样例账号默认密码 `Astra@2026` 不得用于生产，生产部署应设置 `ASTRA_SEED_SAMPLE=false` 或不使用该服务。需要重新导入本地样例数据时，确认无保留数据后执行 `docker compose down -v` 再启动。不要对运行库执行 `01_schema.sql`。
- Compose 生产配置要求设置 `ASTRA_JWT_SECRET`。Nginx 同源部署可留空 `ASTRA_CORS_ALLOWED_ORIGINS`。独立部署前端时填写已批准的完整来源，多个来源以逗号分隔。
- 排障时查看 `docker compose ps -a`、`docker compose logs db-seed` 及脱敏后的服务日志，先检查数据库、Redis 和迁移，再检查应用与反向代理。结束用 `docker compose down` 保留 MySQL 数据卷。
- 只在本机开发后端时可用 `docker compose -f compose.yaml -f compose.dev.yaml up -d --wait mysql redis`。向宿主 JVM 注入 `SPRING_DATASOURCE_URL=jdbc:mysql://127.0.0.1:13306/astra?serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true`、用户名 `astra` 和对应密码，Redis 主机 `127.0.0.1`、端口 `16379` 和密码。按 [后端说明](backend/README.md) 注入两个密钥。JVM 不会自动读取 Compose 的 `.env`。停用时用相同的两个 `-f` 参数执行 `down`。

### 同一局域网内访问

需要用其他设备访问演示环境时，在宿主机的 `.env` 中设置实际局域网 IPv4 地址，例如：

```dotenv
ASTRA_HTTP_BIND=192.168.1.50
ASTRA_HTTP_PORT=8080
```

首次部署按上面的四服务启动命令执行。已启动时，在仓库根目录执行 `docker compose up -d --wait --wait-timeout 240 frontend` 应用新映射，再用 `docker compose port frontend 80` 确认绑定地址和端口。宿主机和同一局域网内的设备均通过 `http://192.168.1.50:8080/login` 访问，地址和端口按实际配置替换。Nginx 同源处理 REST 和 SSE，`ASTRA_CORS_ALLOWED_ORIGINS` 可留空。

使用可信的局域网和样例数据。若宿主机防火墙拦截，只对可信局域网来源放行所选 TCP 端口。只有需要在全部 IPv4 网卡上监听时才显式设为 `ASTRA_HTTP_BIND=0.0.0.0`。验收时在第二台设备上登录，检查工作台、聊天和 Agent SSE，确认 `/actuator/health` 返回 404。演示结束后删除 `ASTRA_HTTP_BIND` 或改回 `127.0.0.1`，再执行同一条 `docker compose up` 命令恢复本机访问。

## PR 验收

使用 JDK 17、Maven 3.9+、Node 24.15+。在仓库根目录逐条执行，任何一步失败都要保留失败记录。安装依赖、下载镜像和 Playwright 浏览器需要网络。

```powershell
Set-Location backend
mvn -B "-Dastra.containers=true" "-Dapi.version=1.43" verify
Set-Location ../frontend
npm ci
npm run verify
npx playwright install chromium
npm run test:e2e
# 保持上面的四服务运行，使用实际端口复验部署入口
$env:ASTRA_E2E_URL = 'http://127.0.0.1:8080'
npm run test:e2e
Remove-Item Env:ASTRA_E2E_URL
Set-Location ..
```

- **backend** 运行单测、ArchUnit、MockMvc 和 Testcontainers。检查 `backend/astra-app/target/surefire-reports/TEST-com.astra.app.DatabaseSmokeTest.xml` 的测试数大于零且跳过、失败、错误均为零。Docker 服务需支持 API 1.43。无 Docker 的 `mvn -B verify` 只能部分自检。
- **frontend** 运行契约与类型漂移校验、ESLint、Vitest 和类型检查构建。分项命令见 [前端说明](frontend/README.md)。已安装 Edge 时可在本机设置 `$env:ASTRA_BROWSER_CHANNEL='msedge'` 代替下载 Chromium。
- **compose** 在隔离环境先于 `backend/` 打包 JAR，再构建镜像并等待四个健康检查与 `db-seed` 完成，校验样例数据数量，测试 Nginx 与部署入口。Playwright 无部署地址时只测 1440×900 和 1024×900 两种尺寸的 preview 页面，有部署地址时额外检查 Actuator 隔离、匿名 API 和两条 SSE 路径的 401 响应。已登录业务和持续推流另按门禁用例验收。
