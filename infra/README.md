# infra

可选的基础设施编排：MySQL 8 + Redis 7 + Nacos 2.2.3（详见 [../docs/CONFIG.md](../docs/CONFIG.md)）。

## 使用

```powershell
cd infra
copy .env.example .env     # 修改 MYSQL_ROOT_PASSWORD
docker compose up -d
docker compose ps
```

- MySQL 首次启动会自动导入 `../sql/my_cloud.sql`
- 若本机已有 MySQL/Redis 占用 3306/6379，先停掉本地服务，或在 `.env` 里改端口
- 只校验语法（不启动容器）：`docker compose --env-file .env.example config -q`

## 目录

```
infra/
├─ docker-compose.yml     # mysql / redis / nacos
├─ .env.example           # 复制成 .env 使用（.env 已 gitignore）
└─ nacos/
   └─ mycloud-common.yaml # 推送到 Nacos 的共享配置（scripts/nacos-push-config.ps1）
```
