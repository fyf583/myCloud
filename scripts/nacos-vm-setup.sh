#!/usr/bin/env bash
# myCloud —— 在虚拟机里诊断并启动 Nacos（Docker 版）
# 用法（在 VM 里）：bash nacos-vm-setup.sh
# 自定义：NACOS_IMAGE=nacos/nacos-server:v2.4.3 NACOS_PORT=8848 bash nacos-vm-setup.sh
set -u

NAME="${NACOS_NAME:-nacos}"
PORT="${NACOS_PORT:-8848}"
IMG="${NACOS_IMAGE:-}"

echo "===== 1. 环境 ====="
echo "arch: $(uname -m)"
free -h 2>/dev/null | awk '/Mem:/{print "mem:  " $2 " total / " $7 " available"}'
if ! command -v docker >/dev/null 2>&1; then
  echo "[X] 没有 docker：请安装 Docker，或改用 zip 方式（见 NACOS.md 方案 B）"
  exit 1
fi
if ! docker info >/dev/null 2>&1; then
  echo "[X] docker 服务没运行：sudo systemctl start docker"
  exit 1
fi
echo "docker: $(docker version --format 'client={{.Client.Version}} server={{.Server.Version}}')"

echo "===== 2. 镜像 ====="
docker images --format '{{.Repository}}:{{.Tag}}  {{.Size}}' | grep -i nacos || echo "(没有 nacos 镜像)"
if [ -z "$IMG" ]; then
  IMG="$(docker images --format '{{.Repository}}:{{.Tag}}' | grep -i 'nacos' | head -n1)"
fi
if [ -z "$IMG" ]; then
  IMG="nacos/nacos-server:v2.3.2"
  echo "[!] 本地没找到 nacos 镜像，尝试拉取 $IMG"
fi
echo "使用镜像: $IMG"
echo "镜像架构: $(docker image inspect "$IMG" --format '{{.Architecture}}' 2>/dev/null || echo unknown)"

echo "===== 3. 旧容器 / 端口 ====="
docker ps -a --filter "name=^/${NAME}$" --format '{{.Names}}  {{.Status}}  {{.Ports}}' || true
if [ -n "$(docker ps -aq --filter "name=^/${NAME}$")" ]; then
  echo "移除旧容器 $NAME ..."
  docker rm -f "$NAME" >/dev/null 2>&1 || true
fi
(ss -lntp 2>/dev/null || netstat -lntp 2>/dev/null) | grep -E ":$PORT|:$((PORT + 1000))|:$((PORT + 1001))" || echo "(端口 $PORT/$((PORT + 1000))/$((PORT + 1001)) 空闲)"

echo "===== 4. 启动容器（standalone）====="
docker run -d --name "$NAME" \
  -e MODE=standalone \
  -e NACOS_AUTH_ENABLE=false \
  -e JVM_XMS=256m -e JVM_XMX=512m -e JVM_XMN=128m \
  -p "$PORT:8848" -p "$((PORT + 1000)):9848" -p "$((PORT + 1001)):9849" \
  --restart unless-stopped \
  "$IMG" || { echo "[X] docker run 失败，用 docker logs $NAME 看原因"; exit 1; }

echo "等待 Nacos 就绪（最多 120 秒）..."
for _ in $(seq 1 60); do
  code="$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/nacos/v1/console/health/readiness" 2>/dev/null || true)"
  if [ "$code" = "200" ]; then echo "Nacos ready (HTTP 200)"; break; fi
  sleep 2
done

echo "===== 5. 状态 ====="
docker ps --filter "name=^/${NAME}$" --format '{{.Names}}  {{.Status}}  {{.Ports}}'
echo "--- 最近日志（启动失败看这里）---"
docker logs --tail 60 "$NAME" 2>&1

echo "===== 6. 防火墙（有则放行）====="
if command -v ufw >/dev/null 2>&1; then
  sudo ufw allow "$PORT/tcp" >/dev/null 2>&1 && echo "ufw: $PORT/tcp ok"
  sudo ufw allow "$((PORT + 1000))/tcp" >/dev/null 2>&1 && echo "ufw: $((PORT + 1000))/tcp ok"
  sudo ufw allow "$((PORT + 1001))/tcp" >/dev/null 2>&1 && echo "ufw: $((PORT + 1001))/tcp ok"
fi
if command -v firewall-cmd >/dev/null 2>&1; then
  sudo firewall-cmd --permanent --add-port="$PORT/tcp" >/dev/null 2>&1
  sudo firewall-cmd --permanent --add-port="$((PORT + 1000))/tcp" >/dev/null 2>&1
  sudo firewall-cmd --permanent --add-port="$((PORT + 1001))/tcp" >/dev/null 2>&1
  sudo firewall-cmd --reload >/dev/null 2>&1 && echo "firewalld: 放行完成"
fi

IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
echo
echo "控制台: http://${IP:-<VM-IP>}:$PORT/nacos"
echo "Windows 侧验证: Test-NetConnection ${IP:-<VM-IP>} -Port $PORT"
