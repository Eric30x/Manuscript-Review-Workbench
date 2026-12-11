# 云服务器部署

以下以腾讯云轻量应用服务器的 Ubuntu 镜像为例。systemd 运行 FastAPI，Tailscale 在同一台服务器上提供 HTTPS。应用只监听 `127.0.0.1:8000`，云防火墙无需放行 8000。

## 安装后端

模板使用 `ubuntu` 用户、代码目录 `/opt/moke` 和数据目录 `/var/lib/moke`。升级已有实例时，先核对现有服务的运行用户、代码目录和数据目录，再调整[服务模板](moke.service)中的路径。保留原来的 `backend/.env` 和数据目录。

在新服务器上以 `ubuntu` 用户执行。

```bash
sudo apt-get update
sudo apt-get install -y git python3 python3-venv curl
sudo install -d -o "$(id -un)" -g "$(id -gn)" /opt/moke
git clone https://github.com/Eric30x/Manuscript-Review-Workbench.git /opt/moke
cd /opt/moke
python3 -m venv .venv
.venv/bin/python -m pip install -r backend/requirements.txt
test -f backend/.env || install -m 600 backend/.env.example backend/.env
```

在服务器上编辑 `backend/.env`，填写自己的 `DEEPSEEK_API_KEY` 和 `WORKBENCH_DEMO_PASSWORD`。将密钥和登录口令只保存在服务器上，`backend/.env.example` 用于记录变量名。演示口令用于 APK 的联机演示登录。

```bash
sudo install -m 644 deploy/moke.service /etc/systemd/system/moke.service
sudo systemctl daemon-reload
sudo systemctl enable --now moke
sudo systemctl status moke --no-pager
curl -fsS http://127.0.0.1:8000/health
curl -sS -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8000/api/manuscripts
```

健康检查应返回 `"status":"ok"` 和 `"ai_ready":true`。未登录访问稿件列表应返回 `401`。模板设置了 `WORKBENCH_REQUIRE_AUTH=1`，稿件、AI 核验和其他业务接口需要有效会话。

## 配置 HTTPS

按 [Tailscale Linux 安装说明](https://tailscale.com/docs/install/linux)安装客户端并登录。私网联调时使用 Serve。需要让手机通过普通互联网访问时，在确认上述登录保护后使用 Funnel。

```bash
# 私网 HTTPS
sudo tailscale serve --bg --https=443 http://127.0.0.1:8000

# 切换为公网 HTTPS
sudo tailscale funnel --bg --https=443 http://127.0.0.1:8000
sudo tailscale funnel status
```

首次使用时，按 CLI 提示在 Tailscale 控制台启用所需功能。Serve 和 Funnel 在同一个 HTTPS 端口上互斥。开启 Funnel 后，状态输出中的 `https://…ts.net` 就是 APK 的后端服务地址。 [Serve 文档](https://tailscale.com/docs/reference/tailscale-cli/serve) · [Funnel 文档](https://tailscale.com/docs/reference/tailscale-cli/funnel)

发布后，从未加入 Tailscale 网络的设备打开地址下的 `/health`，并确认匿名访问 `/api/manuscripts` 返回 `401`。再用 APK 的「联机演示」以写稿人登录，上传一份虚构 Word 稿件，运行 AI 审稿并打开批注。

如需关闭公网入口并恢复私网访问，先关闭 Funnel，再重新启用 Serve。

```bash
sudo tailscale funnel --https=443 off
sudo tailscale serve --bg --https=443 http://127.0.0.1:8000
```
