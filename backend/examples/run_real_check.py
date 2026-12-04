"""用真实模型跑一遍现有核验流程（Phase 1 端到端）。

用法：
  python backend/examples/run_real_check.py --ping   # 只测模型通道通不通
  python backend/examples/run_real_check.py          # 用真实测试稿件跑完整核验

配置全部走环境变量，不写死在代码里：
  DEEPSEEK_API_KEY    必填
  DEEPSEEK_BASE_URL   默认 https://api.deepseek.com（CSU 网关填 https://api.chat.csu.edu.cn/v1）
  DEEPSEEK_MODEL      默认 deepseek-flash
"""

import json
import os
import sys
import time
from pathlib import Path

BACKEND_ROOT = Path(__file__).resolve().parents[1]
if str(BACKEND_ROOT) not in sys.path:
    sys.path.insert(0, str(BACKEND_ROOT))

from dotenv import load_dotenv  # noqa: E402

# 单独跑脚本时也读 backend/.env，否则会误报“未设置 DEEPSEEK_API_KEY”。
load_dotenv(BACKEND_ROOT / ".env")

from ai import verification  # noqa: E402
from ai.ai_review import read_docx_paragraphs, review_docx_files  # noqa: E402

DATA_DIR = Path(__file__).with_name("real_testdata")


def build_client():
    from openai import OpenAI

    api_key = os.getenv("DEEPSEEK_API_KEY")
    if not api_key:
        raise SystemExit("请先设置 DEEPSEEK_API_KEY 环境变量。")
    base_url = os.getenv("DEEPSEEK_BASE_URL", "https://api.deepseek.com").strip()
    timeout = float(os.getenv("DEEPSEEK_TIMEOUT", "120"))
    return OpenAI(api_key=api_key, base_url=base_url, timeout=timeout), base_url


def ping() -> None:
    client, base_url = build_client()
    model = os.getenv("DEEPSEEK_MODEL", "deepseek-flash").strip()
    print(f"base_url = {base_url}")
    print(f"model    = {model}")
    started = time.perf_counter()
    resp = client.chat.completions.create(
        model=model,
        messages=[{"role": "user", "content": "只回复两个字：可以"}],
        max_tokens=64,
    )
    print(f"elapsed  = {int((time.perf_counter() - started) * 1000)} ms")
    print("reply    =", repr(resp.choices[0].message.content))
    # 网关不一定和官方 API 完全一致，这里把原始返回整段打出来便于排查。
    dump = json.dumps(resp.model_dump(), ensure_ascii=False, indent=2)
    print("---- raw response (前 1600 字) ----")
    print(dump[:1600])


def run() -> None:
    client, base_url = build_client()
    model = os.getenv("DEEPSEEK_MODEL", "deepseek-flash").strip()

    manuscript = DATA_DIR / "稿件_校园开放日.docx"
    materials = sorted(p for p in DATA_DIR.glob("*.docx") if p.name != manuscript.name)
    if not manuscript.exists():
        raise SystemExit("缺少测试稿件，先运行 make_real_testdata.py")

    print(f"base_url = {base_url}   model = {model}")
    print(f"稿件     = {manuscript.name}")
    print("材料     =", ", ".join(p.name for p in materials))

    started = time.perf_counter()
    result = review_docx_files(client, manuscript, materials)
    elapsed_ms = int((time.perf_counter() - started) * 1000)

    paragraphs = read_docx_paragraphs(manuscript)
    issues = verification.normalize_issues(result.get("issues", []), paragraphs)

    print(f"\n模型耗时 {elapsed_ms} ms，返回 {len(issues)} 条发现\n")
    header = f"{'ID':<4}{'类型':<14}{'核验状态':<16}{'风险':<8}定位"
    print(header)
    print("-" * 74)
    for item in issues:
        where = f"{item['paragraph_id']} [{item['char_start']},{item['char_end']})"
        print(
            f"{item['issue_id']:<4}{item['category_label']:<14}"
            f"{item['status_label']:<16}{item['severity']:<8}{where}"
        )

    print("\n完整结构化结果：")
    print(json.dumps(issues, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass
    if "--ping" in sys.argv:
        ping()
    else:
        run()
