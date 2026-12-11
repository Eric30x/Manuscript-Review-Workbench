"""后端配置：只从环境变量 / backend/.env 读，代码里不写死任何密钥。

约定（与队长给的接口一致）：
- DEEPSEEK_API_KEY    必填。DeepSeek 的 API Key，也可以写进 backend/.env。
- DEEPSEEK_BASE_URL   可选，默认 https://api.deepseek.com ；换成学校网关就填网关地址。
- DEEPSEEK_MODEL      可选，模型名，默认 deepseek-flash ；换模型只改这里，不碰业务代码。
- DEEPSEEK_TIMEOUT    可选，单次 AI 调用超时秒数，默认 120。
- DEEPSEEK_MAX_TOKENS 可选，单次 AI 返回的最大 token 数，默认 4096。思考型模型会吃掉这部分额度。
- DEEPSEEK_DISABLE_THINKING 可选，默认 1。CSU 网关的 DeepSeek 是思考模型，开启思考会把额度
                      全花在推理上、正文变空，所以默认关掉。换到会拒绝该参数的接口时设成 0。
- WORKBENCH_DATA_DIR  可选，稿件与材料的落盘目录，默认 backend/data。
"""

from __future__ import annotations

import os
from pathlib import Path

from dotenv import load_dotenv

BACKEND_ROOT = Path(__file__).resolve().parents[1]

# backend/.env 存在就自动加载，省得每次开终端都手动 set。
load_dotenv(BACKEND_ROOT / ".env")

DEFAULT_BASE_URL = "https://api.deepseek.com"
DEFAULT_MODEL = "deepseek-flash"
DEFAULT_TIMEOUT = 120.0
DEFAULT_MAX_TOKENS = 4096
DEFAULT_DISABLE_THINKING = "1"


def _env(name: str, default: str = "") -> str:
    return (os.getenv(name) or default).strip()


def api_key() -> str:
    return _env("DEEPSEEK_API_KEY")


def base_url() -> str:
    return _env("DEEPSEEK_BASE_URL", DEFAULT_BASE_URL).rstrip("/")


def model() -> str:
    """业务代码唯一读取模型名的地方。换模型只改 DEEPSEEK_MODEL，不用动 ai_review。"""
    return _env("DEEPSEEK_MODEL", DEFAULT_MODEL)


def timeout() -> float:
    try:
        return float(_env("DEEPSEEK_TIMEOUT", str(DEFAULT_TIMEOUT)))
    except ValueError:
        return DEFAULT_TIMEOUT


def max_tokens() -> int:
    """单次 AI 调用的输出上限。思考模型会把 token 花在推理上，额度太小正文会变空。"""
    try:
        value = int(_env("DEEPSEEK_MAX_TOKENS", str(DEFAULT_MAX_TOKENS)))
    except ValueError:
        return DEFAULT_MAX_TOKENS
    return value if value > 0 else DEFAULT_MAX_TOKENS


def disable_thinking() -> bool:
    """是否关闭模型的思考模式。

    校园网关上的 DeepSeek 属于思考型模型：即使显式关思考，实测仍会把 max_tokens 全部
    用在 reasoning 上，导致 content 为空、核验请求失败。所以默认关闭思考。
    某些接口（如官方 API 的 deepseek-chat）不认这个参数，届时把开关设成 0。
    """
    raw = _env("DEEPSEEK_DISABLE_THINKING", DEFAULT_DISABLE_THINKING).lower()
    return raw not in ("0", "false", "no", "off")


def data_dir() -> Path:
    raw = _env("WORKBENCH_DATA_DIR")
    return Path(raw).expanduser().resolve() if raw else BACKEND_ROOT / "data"


def demo_password() -> str:
    """空值保留原有的单机 API 调试模式。"""
    return _env("WORKBENCH_DEMO_PASSWORD")


def demo_final_password() -> str:
    return _env("WORKBENCH_DEMO_FINAL_PASSWORD")


def mysql_url() -> str:
    return _env("WORKBENCH_MYSQL_URL")


def _bool_env(name: str, default: str = "1") -> bool:
    raw = _env(name, default).lower()
    return raw not in ("0", "false", "no", "off")


def require_check() -> bool:
    """送审或重提前是否要求当前版本先完成一次检查，默认开启。"""
    return _bool_env("WORKBENCH_REQUIRE_CHECK", "1")


def require_auth() -> bool:
    """公网部署时要求业务接口使用有效会话。"""
    return _bool_env("WORKBENCH_REQUIRE_AUTH", "0")


def auto_seed() -> bool:
    """稿件目录为空时是否自动灌入演示数据，默认开启。"""
    return _bool_env("WORKBENCH_AUTO_SEED", "1")


def demo_reset_enabled() -> bool:
    shared_password = demo_password()
    final_password = demo_final_password()
    return bool(
        _env("WORKBENCH_ENABLE_DEMO_RESET").lower() in ("1", "true", "yes", "on")
        and shared_password and final_password and final_password != shared_password
    )
