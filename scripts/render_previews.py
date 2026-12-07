#!/usr/bin/env python3
"""
Render RAMForge GitHub Social Preview (1280x640) and 3-Screen Showcase (1280x720)
using headless Google Chrome + Pillow verification.
"""

import base64
import os
import subprocess
import tempfile
from PIL import Image


def img_to_data_uri(path: str) -> str:
    with open(path, "rb") as f:
        b64 = base64.b64encode(f.read()).decode("ascii")
    return f"data:image/png;base64,{b64}"


def build_og_html(icon_uri: str) -> str:
    return f"""<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
  * {{ box-sizing: border-box; margin: 0; padding: 0; }}
  html, body {{
    width: 1280px; height: 640px; overflow: hidden;
    background: radial-gradient(circle at 75% 25%, #0e2a47 0%, #091220 55%, #050a14 100%);
    font-family: -apple-system, "Noto Sans CJK SC", "Liberation Sans", sans-serif;
    color: #f8fafc;
  }}
  .grid {{
    position: absolute; inset: 0;
    background-image:
      linear-gradient(to right, rgba(56,189,248,0.06) 1px, transparent 1px),
      linear-gradient(to bottom, rgba(56,189,248,0.06) 1px, transparent 1px);
    background-size: 48px 48px;
  }}
  .wrap {{
    position: relative; z-index: 2;
    width: 1280px; height: 640px;
    padding: 56px 68px;
    display: flex; align-items: center; justify-content: space-between; gap: 44px;
  }}
  .left {{ flex: 1.2; }}
  .brand {{
    display: flex; align-items: center; gap: 22px; margin-bottom: 24px;
  }}
  .icon {{
    width: 96px; height: 96px; border-radius: 22px;
    box-shadow: 0 18px 42px rgba(34,211,238,0.32), 0 0 0 1px rgba(56,189,248,0.4);
  }}
  .pill {{
    display: inline-block; padding: 5px 14px; border-radius: 999px;
    background: rgba(34,211,238,0.14); border: 1px solid rgba(34,211,238,0.45);
    color: #38bdf8; font-size: 16px; font-weight: 700; letter-spacing: 0.4px;
    margin-bottom: 8px;
  }}
  h1 {{
    font-size: 56px; font-weight: 800; letter-spacing: -1px; line-height: 1.08;
  }}
  .sub {{
    font-size: 24px; line-height: 1.45; color: #cbd5e1; margin-top: 14px; max-width: 660px;
  }}
  .sub strong {{ color: #38bdf8; font-weight: 700; }}
  .badges {{
    display: flex; flex-wrap: wrap; gap: 10px; margin-top: 28px;
  }}
  .badge {{
    padding: 9px 16px; border-radius: 12px;
    background: rgba(15, 23, 42, 0.85);
    border: 1px solid rgba(148, 163, 184, 0.28);
    font-size: 16px; font-weight: 600; color: #e2e8f0;
  }}
  .badge.accent {{ border-color: rgba(52,211,153,0.5); color: #6ee7b7; }}
  .badge.warn {{ border-color: rgba(251,146,60,0.5); color: #fdba74; }}
  .card {{
    width: 440px; height: 470px;
    border-radius: 28px;
    background: rgba(13, 21, 36, 0.92);
    border: 1px solid rgba(56, 189, 248, 0.35);
    box-shadow: 0 28px 65px rgba(0, 0, 0, 0.65);
    padding: 26px;
    display: flex; flex-direction: column; justify-content: space-between;
  }}
  .card-head {{
    display: flex; justify-content: space-between; align-items: center;
    font-size: 15px; color: #94a3b8; font-weight: 600;
  }}
  .live-dot {{
    display: inline-flex; align-items: center; gap: 7px; color: #34d399; font-weight: 700;
  }}
  .live-dot span {{
    width: 9px; height: 9px; border-radius: 50%; background: #34d399;
    box-shadow: 0 0 10px #34d399;
  }}
  .kpi-row {{ display: grid; grid-template-columns: 1fr 1fr; gap: 12px; }}
  .kpi {{
    background: rgba(30, 41, 59, 0.65); border-radius: 14px; padding: 14px;
    border: 1px solid rgba(148,163,184,0.16);
  }}
  .kpi .k {{ font-size: 12px; color: #94a3b8; margin-bottom: 4px; }}
  .kpi .v {{ font-size: 26px; font-weight: 800; font-family: "DejaVu Sans Mono", monospace; }}
  .cyan {{ color: #22d3ee; }}
  .green {{ color: #34d399; }}
  .orange {{ color: #fb923c; }}
  .mint {{ color: #5eead4; }}
  .chart-box {{
    background: rgba(15, 23, 42, 0.75); border-radius: 16px; padding: 14px;
    border: 1px solid rgba(56,189,248,0.2);
  }}
  .chart-title {{ font-size: 13px; color: #94a3b8; margin-bottom: 8px; display: flex; justify-content: space-between; }}
  .footer-url {{
    margin-top: 20px; font-size: 15px; color: #64748b; font-family: "DejaVu Sans Mono", monospace;
  }}
</style>
</head>
<body>
<div class="grid"></div>
<div class="wrap">
  <div class="left">
    <div class="brand">
      <img class="icon" src="{icon_uri}" />
      <div>
        <div class="pill">OPEN SOURCE · iOS 17–27+ &amp; iPadOS · FREE IPA</div>
        <h1>RAMForge</h1>
      </div>
    </div>
    <p class="sub">
      Native <strong>iOS Memory Stress &amp; Jetsam OOM Laboratory</strong><br/>
      iOS 27 原生内存压力测试 · 物理足迹遥测 · 泄漏回归 · Metal 联合压测
    </p>
    <div class="badges">
      <div class="badge accent">Mach phys_footprint</div>
      <div class="badge">xorshift64* Touch Pages</div>
      <div class="badge warn">Jetsam OOM Probe</div>
      <div class="badge">Metal GPU + CPU</div>
      <div class="badge">120Hz FPS &amp; Janks</div>
      <div class="badge">PDF / CSV / JSON</div>
    </div>
    <div class="footer-url">github.com/StarrySkyehk/RAMForge_Ios · AltStore / SideStore / TrollStore</div>
  </div>
  <div class="card">
    <div class="card-head">
      <div class="live-dot"><span></span>LIVE TELEMETRY</div>
      <div>iPhone 17 Pro · iOS 27.2</div>
    </div>
    <div class="kpi-row">
      <div class="kpi"><div class="k">FOOTPRINT (iOS PSS)</div><div class="v cyan">3,842 MB</div></div>
      <div class="kpi"><div class="k">JETSAM HEADROOM</div><div class="v green">1,120 MB</div></div>
      <div class="kpi"><div class="k">MEM BANDWIDTH</div><div class="v orange">38.4 GB/s</div></div>
      <div class="kpi"><div class="k">FOREGROUND FPS</div><div class="v mint">120 FPS</div></div>
    </div>
    <div class="chart-box">
      <div class="chart-title"><span>Stress vs System Response</span><span style="color:#fb923c;">● MemWarn @ +18.4s</span></div>
      <svg viewBox="0 0 360 140" width="100%" height="140">
        <line x1="0" y1="35" x2="360" y2="35" stroke="rgba(148,163,184,0.15)" stroke-width="1"/>
        <line x1="0" y1="70" x2="360" y2="70" stroke="rgba(148,163,184,0.15)" stroke-width="1"/>
        <line x1="0" y1="105" x2="360" y2="105" stroke="rgba(148,163,184,0.15)" stroke-width="1"/>
        <!-- Target dashed -->
        <polyline fill="none" stroke="#fb923c" stroke-width="2" stroke-dasharray="6,4"
          points="8,125 65,125 65,98 130,98 130,68 195,68 195,38 265,38 265,24 352,24"/>
        <!-- Sys Available -->
        <polyline fill="none" stroke="#34d399" stroke-width="2.4"
          points="8,30 75,38 140,58 205,84 270,104 352,112"/>
        <!-- Footprint -->
        <polyline fill="none" stroke="#22d3ee" stroke-width="3.2"
          points="8,125 66,122 72,98 131,96 138,69 196,67 204,40 268,37 274,25 352,25"/>
        <!-- Warning rule -->
        <line x1="274" y1="6" x2="274" y2="136" stroke="#ef4444" stroke-width="1.6" stroke-dasharray="4,3"/>
      </svg>
    </div>
  </div>
</div>
</body>
</html>"""


def build_showcase_html(icon_uri: str) -> str:
    return f"""<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8">
<style>
  * {{ box-sizing: border-box; margin: 0; padding: 0; }}
  html, body {{
    width: 1280px; height: 720px; overflow: hidden;
    background: linear-gradient(135deg, #060b16 0%, #0b1528 50%, #07111f 100%);
    font-family: -apple-system, "Noto Sans CJK SC", "Liberation Sans", sans-serif;
    color: #f8fafc;
  }}
  .wrap {{
    width: 1280px; height: 720px; padding: 34px 44px;
    display: flex; flex-direction: column; justify-content: space-between;
  }}
  .top {{
    display: flex; align-items: center; justify-content: space-between;
  }}
  .title-row {{ display: flex; align-items: center; gap: 14px; }}
  .title-row img {{ width: 44px; height: 44px; border-radius: 10px; }}
  .title-row h2 {{ font-size: 24px; font-weight: 800; }}
  .title-row p {{ font-size: 14px; color: #94a3b8; }}
  .tag {{
    padding: 7px 14px; border-radius: 999px; font-size: 13px; font-weight: 700;
    background: rgba(34,211,238,0.14); border: 1px solid rgba(34,211,238,0.4); color: #38bdf8;
  }}
  .phones {{
    display: grid; grid-template-columns: repeat(3, 1fr); gap: 28px; height: 575px; align-items: stretch;
  }}
  .phone {{
    background: #0f172a;
    border: 3px solid #334155;
    border-radius: 34px;
    padding: 16px 18px;
    box-shadow: 0 24px 48px rgba(0,0,0,0.65);
    display: flex; flex-direction: column; gap: 11px;
  }}
  .notch {{
    width: 96px; height: 18px; border-radius: 999px; background: #020617; margin: 0 auto 2px;
  }}
  .nav {{
    display: flex; justify-content: space-between; align-items: center;
    font-size: 17px; font-weight: 800;
  }}
  .seg {{
    display: flex; background: #1e293b; border-radius: 8px; padding: 2px; font-size: 11px;
  }}
  .seg span {{ padding: 3px 9px; border-radius: 6px; color: #94a3b8; }}
  .seg span.on {{ background: #334155; color: #f8fafc; font-weight: 700; }}
  .box {{
    background: #162136; border-radius: 14px; padding: 11px 12px;
    border: 1px solid rgba(148,163,184,0.14);
  }}
  .gauge-row {{ display: flex; align-items: center; gap: 14px; }}
  .ring {{
    width: 72px; height: 72px; border-radius: 50%;
    background: conic-gradient(#22d3ee 0deg 220deg, #fb923c 220deg 265deg, rgba(255,255,255,0.08) 265deg 360deg);
    display: flex; align-items: center; justify-content: center; flex-shrink: 0;
  }}
  .ring-in {{
    width: 54px; height: 54px; border-radius: 50%; background: #162136;
    display: flex; flex-direction: column; align-items: center; justify-content: center;
    font-size: 13px; font-weight: 800; color: #22d3ee;
  }}
  .mini-grid {{ display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }}
  .mini {{ background: #162136; border-radius: 12px; padding: 9px 10px; border: 1px solid rgba(148,163,184,0.12); }}
  .mini .k {{ font-size: 10px; color: #94a3b8; }}
  .mini .v {{ font-size: 15px; font-weight: 800; margin-top: 2px; font-family: "DejaVu Sans Mono", monospace; }}
  .row {{ display: flex; justify-content: space-between; align-items: center; padding: 6px 0; font-size: 12px; border-bottom: 1px solid rgba(148,163,184,0.1); }}
  .row:last-child {{ border-bottom: none; }}
  .chip-row {{ display: flex; flex-wrap: wrap; gap: 6px; margin-top: 6px; }}
  .chip {{ font-size: 10.5px; padding: 4px 8px; border-radius: 8px; background: #1e293b; color: #cbd5e1; font-weight: 600; }}
  .chip.on {{ background: rgba(34,211,238,0.2); border: 1px solid #22d3ee; color: #22d3ee; }}
  .cta {{
    margin-top: auto; text-align: center; padding: 11px; border-radius: 12px;
    background: linear-gradient(90deg, #06b6d4, #2563eb); font-weight: 800; font-size: 13px;
  }}
  .delta-pos {{ color: #34d399; font-weight: 700; font-family: "DejaVu Sans Mono", monospace; }}
  .delta-neg {{ color: #f87171; font-weight: 700; font-family: "DejaVu Sans Mono", monospace; }}
</style>
</head>
<body>
<div class="wrap">
  <div class="top">
    <div class="title-row">
      <img src="{icon_uri}" />
      <div>
        <h2>RAMForge for iOS 27 — Feature Showcase</h2>
        <p>实时 Mach 遥测仪表盘 · 9 大压力模式工坊 · 多设备测试报告与跨版本对比</p>
      </div>
    </div>
    <div class="tag">Xcode 27.2 · iOS 27.2 SDK · SwiftUI + C/Mach + Metal</div>
  </div>

  <div class="phones">
    <!-- Screen 1: Live Telemetry -->
    <div class="phone">
      <div class="notch"></div>
      <div class="nav">
        <span>Live Telemetry</span>
        <div class="seg"><span>Simple</span><span class="on">Full</span></div>
      </div>
      <div class="box gauge-row">
        <div class="ring"><div class="ring-in">1,542<span style="font-size:8px;color:#94a3b8;">MB</span></div></div>
        <div>
          <div style="font-size:13px;font-weight:700;">iPhone 17 Pro Max</div>
          <div style="font-size:11px;color:#94a3b8;margin:3px 0;">iOS 27.2 · 12 GB · 120Hz</div>
          <div style="font-size:11px;color:#34d399;font-weight:700;">Jetsam Headroom: 3,420 MB</div>
        </div>
      </div>
      <div class="mini-grid">
        <div class="mini"><div class="k">RSS / VSZ</div><div class="v" style="color:#c084fc;">1.61 / 3.9 GB</div></div>
        <div class="mini"><div class="k">Foreground FPS</div><div class="v" style="color:#5eead4;">119 FPS</div></div>
        <div class="mini"><div class="k">Mem Bandwidth</div><div class="v" style="color:#22d3ee;">38,420 MB/s</div></div>
        <div class="mini"><div class="k">Thermal / Warn</div><div class="v" style="color:#fbbf24;">Fair · 0</div></div>
      </div>
      <div class="box">
        <div style="font-size:11px;font-weight:700;margin-bottom:6px;">Stress &amp; System Response Overlay</div>
        <svg viewBox="0 0 280 120" width="100%" height="120">
          <line x1="0" y1="30" x2="280" y2="30" stroke="rgba(148,163,184,0.14)"/>
          <line x1="0" y1="60" x2="280" y2="60" stroke="rgba(148,163,184,0.14)"/>
          <line x1="0" y1="90" x2="280" y2="90" stroke="rgba(148,163,184,0.14)"/>
          <polyline fill="none" stroke="#fb923c" stroke-width="1.6" stroke-dasharray="5,3"
            points="4,106 50,106 50,76 110,76 110,48 180,48 180,24 274,24"/>
          <polyline fill="none" stroke="#34d399" stroke-width="2"
            points="4,22 65,30 120,46 185,68 274,78"/>
          <polyline fill="none" stroke="#22d3ee" stroke-width="2.6"
            points="4,106 52,104 56,77 112,75 117,49 182,47 188,25 274,25"/>
        </svg>
      </div>
      <div class="box" style="font-size:10.5px;color:#94a3b8;">
        <strong style="color:#38bdf8;">[+18.0s]</strong> StepRamp -> 1536 MB (xorshift64* per 16KB page)
      </div>
    </div>

    <!-- Screen 2: Stress Forge -->
    <div class="phone">
      <div class="notch"></div>
      <div class="nav">
        <span>Stress Forge</span>
        <span style="font-size:11px;color:#38bdf8;">Presets (8)</span>
      </div>
      <div class="box">
        <div style="font-size:11px;color:#94a3b8;font-weight:700;">STRESS MODE</div>
        <div class="chip-row">
          <span class="chip on">Fixed</span>
          <span class="chip">Step Ramp</span>
          <span class="chip">Pulse</span>
          <span class="chip">1h Hold</span>
          <span class="chip">Leak Probe</span>
          <span class="chip">Frag</span>
          <span class="chip">OOM Safe</span>
          <span class="chip">Script</span>
        </div>
      </div>
      <div class="box">
        <div class="row"><span>Target Size</span><strong style="color:#22d3ee;">1,024 MB (1 GB)</strong></div>
        <div class="row"><span>Duration</span><strong>60s</strong></div>
        <div class="row"><span>Block Size</span><strong>Mixed (64KB–16MB)</strong></div>
        <div class="row"><span>Allocator API</span><strong>vm_allocate</strong></div>
        <div class="row"><span>Touch Pages</span><strong style="color:#34d399;">Write Per Page (16KB)</strong></div>
        <div class="row"><span>Threads &amp; RW</span><strong>4 Threads · Mixed R/W</strong></div>
      </div>
      <div class="box">
        <div class="row"><span>CPU + Metal GPU Load</span><strong style="color:#fb923c;">CPU 70% · GPU 60%</strong></div>
        <div class="row"><span>Safety Guard</span><strong style="color:#34d399;">Stop @ 128MB Headroom</strong></div>
      </div>
      <div class="cta">▶ Start Stress Test</div>
    </div>

    <!-- Screen 3: Reports & Comparison -->
    <div class="phone">
      <div class="notch"></div>
      <div class="nav">
        <span>Report Comparison</span>
        <span style="font-size:11px;color:#22d3ee;">PDF · CSV · JSON</span>
      </div>
      <div class="mini-grid">
        <div class="mini"><div class="k" style="color:#22d3ee;">BASELINE (A)</div><div style="font-size:12px;font-weight:700;margin-top:2px;">iPhone 17 Pro</div><div class="k">iOS 26.5 · 60s</div></div>
        <div class="mini"><div class="k" style="color:#fb923c;">CANDIDATE (B)</div><div style="font-size:12px;font-weight:700;margin-top:2px;">iPhone 17 Pro</div><div class="k">iOS 27.2 · 60s</div></div>
      </div>
      <div class="box">
        <div style="font-size:11px;font-weight:700;margin-bottom:6px;">Footprint Overlay (A vs B)</div>
        <svg viewBox="0 0 280 95" width="100%" height="95">
          <line x1="0" y1="30" x2="280" y2="30" stroke="rgba(148,163,184,0.14)"/>
          <line x1="0" y1="65" x2="280" y2="65" stroke="rgba(148,163,184,0.14)"/>
          <polyline fill="none" stroke="#22d3ee" stroke-width="2.2"
            points="6,84 55,62 115,44 175,30 272,26"/>
          <polyline fill="none" stroke="#fb923c" stroke-width="2.2"
            points="6,84 55,58 115,38 175,20 272,14"/>
        </svg>
      </div>
      <div class="box">
        <div class="row"><span>Peak Footprint</span><span>4,980 vs 5,410</span><span class="delta-pos">+430 MB</span></div>
        <div class="row"><span>Avg FPS</span><span>116.2 vs 119.4</span><span class="delta-pos">+3.2</span></div>
        <div class="row"><span>Jank Count</span><span>6 vs 1</span><span class="delta-pos">-5</span></div>
        <div class="row"><span>Bandwidth</span><span>35.1 vs 38.4 GB/s</span><span class="delta-pos">+3.3</span></div>
        <div class="row"><span>Leak Slope</span><span>0.01 MB/cycle</span><span class="delta-pos">Clean</span></div>
      </div>
      <div class="box" style="display:flex;justify-content:space-around;font-size:11px;font-weight:700;color:#38bdf8;">
        <span>Share PDF</span><span>Export CSV</span><span>Copy ramforge://</span>
      </div>
    </div>
  </div>
</div>
</body>
</html>"""


def render_html_to_png(html_content: str, width: int, height: int, output_path: str) -> None:
    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    with tempfile.NamedTemporaryFile("w", suffix=".html", delete=False, encoding="utf-8") as tf:
        tf.write(html_content)
        html_path = tf.name

    try:
        cmd = [
            "/usr/bin/google-chrome",
            "--headless=new",
            "--disable-gpu",
            "--no-sandbox",
            "--hide-scrollbars",
            "--force-device-scale-factor=1",
            f"--window-size={width},{height}",
            f"--screenshot={output_path}",
            f"file://{html_path}",
        ]
        subprocess.run(cmd, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    finally:
        if os.path.exists(html_path):
            os.remove(html_path)

    with Image.open(output_path) as im:
        if im.size != (width, height):
            cropped = im.crop((0, 0, min(im.width, width), min(im.height, height)))
            if cropped.size != (width, height):
                cropped = cropped.resize((width, height), Image.Resampling.LANCZOS)
            cropped.save(output_path, "PNG")
    with Image.open(output_path) as final_im:
        print(f"Rendered {output_path}: {final_im.size} mode={final_im.mode}")


def main() -> None:
    repo_root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    icon_path = os.path.join(repo_root, "docs", "assets", "icon.png")
    icon_uri = img_to_data_uri(icon_path)

    render_html_to_png(
        build_og_html(icon_uri),
        1280,
        640,
        os.path.join(repo_root, "docs", "og-preview.png"),
    )
    render_html_to_png(
        build_showcase_html(icon_uri),
        1280,
        720,
        os.path.join(repo_root, "docs", "assets", "preview-showcase.png"),
    )


if __name__ == "__main__":
    main()
