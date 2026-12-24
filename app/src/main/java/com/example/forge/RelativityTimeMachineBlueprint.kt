package com.example.forge

import java.io.File

/**
 * Physics-accurate Special & General Relativity Time Dilation ("Forward Time Machine")
 * runnable offline inside LocalForge's App Forge Live WebView Sandbox and exportable as ZIP.
 */
object RelativityTimeMachineBlueprint {

    fun writeTo(dir: File) {
        File(dir, "index.html").writeText(INDEX_HTML)
        File(dir, "styles.css").writeText(STYLES_CSS)
        File(dir, "app.js").writeText(APP_JS)
    }

    private val INDEX_HTML = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>Relativity Time Machine</title>
          <link rel="stylesheet" href="styles.css" />
        </head>
        <body>
          <main class="wrap">
            <header class="head">
              <span class="badge">SPECIAL + GENERAL RELATIVITY · OFFLINE</span>
              <h1>Relativity Time Machine</h1>
              <p class="eq">γ = 1 / √(1 − v²/c²) &nbsp;·&nbsp; Δt' = Δt √(1 − 2GM/rc²)</p>
            </header>

            <section class="presets" id="presets">
              <button data-preset="gps" class="chip active">GPS Orbit</button>
              <button data-preset="iss" class="chip">ISS</button>
              <button data-preset="c50" class="chip">0.5c</button>
              <button data-preset="c90" class="chip">0.9c</button>
              <button data-preset="c99" class="chip">0.99c</button>
              <button data-preset="bh" class="chip">Black Hole</button>
            </section>

            <section class="canvas-card">
              <canvas id="wellCanvas" width="360" height="170"></canvas>
              <div class="readout-grid">
                <div class="stat">
                  <span class="k">LORENTZ γ</span>
                  <span class="v cyan" id="gammaVal">1.000</span>
                </div>
                <div class="stat">
                  <span class="k">GRAV FACTOR</span>
                  <span class="v violet" id="gravVal">1.000</span>
                </div>
                <div class="stat">
                  <span class="k">NET RATE</span>
                  <span class="v amber" id="netVal">1.000×</span>
                </div>
              </div>
            </section>

            <section class="clocks">
              <div class="clock-box">
                <span class="k">TRAVELER PROPER TIME (Δτ)</span>
                <div class="clock-num cyan" id="shipClock">00:00:00.0</div>
              </div>
              <div class="clock-box">
                <span class="k">EARTH COORDINATE TIME (Δt)</span>
                <div class="clock-num amber" id="earthClock">00:00:00.0</div>
              </div>
            </section>

            <section class="controls">
              <label class="ctrl">
                <div class="ctrl-row">
                  <span>Velocity (v / c)</span>
                  <strong id="vLabel">0.0000c</strong>
                </div>
                <input type="range" id="vSlider" min="0" max="0.999" step="0.001" value="0" />
              </label>

              <label class="ctrl">
                <div class="ctrl-row">
                  <span>Gravity Well Depth (r_s / r)</span>
                  <strong id="gLabel">0.000</strong>
                </div>
                <input type="range" id="gSlider" min="0" max="0.98" step="0.005" value="0" />
              </label>

              <label class="ctrl">
                <div class="ctrl-row">
                  <span>Onboard Voyage Duration</span>
                  <strong id="tripLabel">1.0 yr</strong>
                </div>
                <input type="range" id="tripSlider" min="0.1" max="20" step="0.1" value="1" />
              </label>
            </section>

            <section class="leap-card">
              <div class="k">FORWARD TIME LEAP PROJECTION</div>
              <div class="leap-main" id="leapSummary">1.0 yr onboard → 1.00 yr on Earth</div>
              <div class="leap-sub" id="gpsNote">GPS satellites gain +38.5 µs/day (+45.7 µs gravity − 7.2 µs velocity); without relativistic correction, GPS drifts ~11.5 km/day.</div>
            </section>
          </main>
          <script src="app.js"></script>
        </body>
        </html>
    """.trimIndent()

    private val STYLES_CSS = """
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
          background: radial-gradient(circle at top, #151f33, #0b0e14 62%);
          color: #f3f6fb;
          font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
          padding: 14px;
          min-height: 100vh;
        }
        .wrap { max-width: 480px; margin: 0 auto; display: flex; flex-direction: column; gap: 12px; }
        .badge {
          display: inline-block; font-size: 10px; letter-spacing: 0.14em;
          padding: 4px 10px; border-radius: 999px; color: #22d3ee;
          background: rgba(34, 211, 238, 0.12); border: 1px solid rgba(34, 211, 238, 0.35);
          margin-bottom: 6px;
        }
        h1 { font-size: 22px; letter-spacing: -0.02em; }
        .eq { font-family: monospace; font-size: 11px; color: #9aa8c2; margin-top: 4px; }
        .presets { display: flex; flex-wrap: wrap; gap: 6px; }
        .chip {
          background: #161e2e; color: #cbd5e1; border: 1px solid #2b3851;
          border-radius: 999px; padding: 7px 12px; font-size: 12px; font-weight: 600; cursor: pointer;
        }
        .chip.active { background: rgba(34, 211, 238, 0.18); color: #22d3ee; border-color: #22d3ee; }
        .canvas-card, .controls, .leap-card {
          background: rgba(17, 22, 33, 0.92); border: 1px solid #243047;
          border-radius: 16px; padding: 12px;
        }
        #wellCanvas { width: 100%; height: 155px; display: block; border-radius: 10px; background: #070a0f; }
        .readout-grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; margin-top: 10px; }
        .stat { background: #101624; border: 1px solid #1f2b40; border-radius: 10px; padding: 8px; text-align: center; }
        .k { display: block; font-family: monospace; font-size: 9px; letter-spacing: 0.08em; color: #9aa8c2; }
        .v { font-family: monospace; font-size: 15px; font-weight: 700; margin-top: 3px; display: block; }
        .cyan { color: #22d3ee; }
        .violet { color: #a78bfa; }
        .amber { color: #ffb020; }
        .clocks { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
        .clock-box { background: #111621; border: 1px solid #243047; border-radius: 14px; padding: 10px; }
        .clock-num { font-family: monospace; font-size: 19px; font-weight: 700; margin-top: 4px; }
        .controls { display: flex; flex-direction: column; gap: 12px; }
        .ctrl { display: flex; flex-direction: column; gap: 6px; font-size: 13px; }
        .ctrl-row { display: flex; justify-content: space-between; align-items: center; }
        input[type="range"] { width: 100%; accent-color: #22d3ee; }
        .leap-main { font-size: 17px; font-weight: 700; color: #34d399; margin: 6px 0; }
        .leap-sub { font-size: 12px; color: #9aa8c2; line-height: 1.45; }
    """.trimIndent()

    private val APP_JS = """
        const vSlider = document.getElementById('vSlider');
        const gSlider = document.getElementById('gSlider');
        const tripSlider = document.getElementById('tripSlider');
        const vLabel = document.getElementById('vLabel');
        const gLabel = document.getElementById('gLabel');
        const tripLabel = document.getElementById('tripLabel');
        const gammaVal = document.getElementById('gammaVal');
        const gravVal = document.getElementById('gravVal');
        const netVal = document.getElementById('netVal');
        const shipClock = document.getElementById('shipClock');
        const earthClock = document.getElementById('earthClock');
        const leapSummary = document.getElementById('leapSummary');
        const gpsNote = document.getElementById('gpsNote');
        const canvas = document.getElementById('wellCanvas');
        const ctx = canvas.getContext('2d');

        let modePreset = 'gps';
        let shipSec = 0;
        let earthSec = 0;
        let lastTs = performance.now();
        let phase = 0;

        const presets = {
          gps: {
            v: 0.0000129, g: 0.0,
            note: 'GPS (20,200 km, 3.87 km/s): +45.7 µs/day gravitational speedup − 7.2 µs/day SR velocity slowdown = +38.5 µs/day net. Uncorrected, GPS drifts ~11.5 km/day.'
          },
          iss: {
            v: 0.0000255, g: 0.0,
            note: 'ISS (408 km, 7.66 km/s): velocity slowdown (−31.2 µs/day) beats weak altitude gain (+3.4 µs/day) → net −27.8 µs/day slower than Earth surface.'
          },
          c50: { v: 0.5, g: 0.0, note: 'At v = 0.50c, γ = 1.155 — moving clocks tick 13.4% slower than Earth clocks.' },
          c90: { v: 0.9, g: 0.0, note: 'At v = 0.90c, γ = 2.294 — 1 onboard year leaps 2.294 years into Earth’s future.' },
          c99: { v: 0.99, g: 0.0, note: 'At v = 0.99c, γ = 7.089 — 1 onboard year leaps 7.089 years forward in Earth time.' },
          bh:  { v: 0.25, g: 0.95, note: 'Near Schwarzschild horizon (r ≈ 1.053 r_s): gravity well slows proper time by √(1 − 0.95) = 0.224× (4.47× slower than deep space).' }
        };

        document.querySelectorAll('#presets .chip').forEach(btn => {
          btn.addEventListener('click', () => {
            document.querySelectorAll('#presets .chip').forEach(b => b.classList.remove('active'));
            btn.classList.add('active');
            modePreset = btn.dataset.preset;
            const p = presets[modePreset];
            vSlider.value = p.v;
            gSlider.value = p.g;
            gpsNote.textContent = p.note;
            updateMath();
          });
        });

        [vSlider, gSlider, tripSlider].forEach(el => {
          el.addEventListener('input', () => {
            modePreset = 'custom';
            document.querySelectorAll('#presets .chip').forEach(b => b.classList.remove('active'));
            updateMath();
          });
        });

        function currentFactors() {
          const beta = parseFloat(vSlider.value);
          const rsOverR = parseFloat(gSlider.value);
          const gamma = 1 / Math.sqrt(Math.max(1e-9, 1 - beta * beta));
          const gravFactor = Math.sqrt(Math.max(1e-6, 1 - rsOverR));
          const earthPerShip = gamma / gravFactor; // dt / dtau
          return { beta, rsOverR, gamma, gravFactor, earthPerShip };
        }

        function updateMath() {
          const { beta, rsOverR, gamma, gravFactor, earthPerShip } = currentFactors();
          const tripYrs = parseFloat(tripSlider.value);

          vLabel.textContent = beta.toFixed(3) + 'c';
          gLabel.textContent = rsOverR.toFixed(3);
          tripLabel.textContent = tripYrs.toFixed(1) + ' yr';

          gammaVal.textContent = gamma.toFixed(3);
          gravVal.textContent = gravFactor.toFixed(3);
          netVal.textContent = earthPerShip.toFixed(2) + '×';

          if (modePreset === 'gps') {
            leapSummary.textContent = 'GPS Net Offset: +38.5 µs/day (+14.0 ms/yr ahead)';
          } else if (modePreset === 'iss') {
            leapSummary.textContent = 'ISS Net Offset: −27.8 µs/day (−10.1 ms/yr behind)';
          } else {
            const earthYrs = tripYrs * earthPerShip;
            const arrivalYear = Math.round(2026 + earthYrs);
            leapSummary.textContent = tripYrs.toFixed(1) + ' yr onboard → ' + earthYrs.toFixed(2) + ' yr on Earth (Year ' + arrivalYear + ')';
          }
        }

        function fmtClock(sec) {
          const h = Math.floor(sec / 3600) % 24;
          const m = Math.floor(sec / 60) % 60;
          const s = (sec % 60).toFixed(1).padStart(4, '0');
          return String(h).padStart(2, '0') + ':' + String(m).padStart(2, '0') + ':' + s;
        }

        function drawWell(beta, rsOverR, earthPerShip) {
          const w = canvas.width;
          const h = canvas.height;
          ctx.clearRect(0, 0, w, h);

          // Warped spacetime grid
          const depth = 16 + rsOverR * 96 + beta * 24;
          ctx.strokeStyle = 'rgba(34, 211, 238, 0.25)';
          ctx.lineWidth = 1;
          for (let row = 0; row < 6; row++) {
            const y0 = 24 + row * 22;
            ctx.beginPath();
            for (let x = 0; x <= w; x += 6) {
              const dx = (x - w / 2) / (w * 0.22);
              const dip = depth * Math.exp(-dx * dx);
              const y = y0 + dip * (1 - row * 0.08);
              if (x === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
            }
            ctx.stroke();
          }

          // Orbiting clock pulse
          phase += 0.03 + beta * 0.14;
          const ox = w / 2 + Math.cos(phase) * (w * 0.32);
          const dx = (ox - w / 2) / (w * 0.22);
          const oy = 48 + depth * Math.exp(-dx * dx) + Math.sin(phase) * 14;

          ctx.fillStyle = '#a78bfa';
          ctx.beginPath();
          ctx.arc(w / 2, 48 + depth * 0.85, 6 + rsOverR * 10, 0, Math.PI * 2);
          ctx.fill();

          ctx.fillStyle = '#ffb020';
          ctx.beginPath();
          ctx.arc(ox, oy, 5, 0, Math.PI * 2);
          ctx.fill();

          ctx.fillStyle = '#9aa8c2';
          ctx.font = '11px monospace';
          ctx.fillText('dt/dτ = ' + earthPerShip.toFixed(3) + '×', 10, 18);
        }

        function tick(now) {
          const dt = Math.min(0.1, (now - lastTs) / 1000);
          lastTs = now;
          const { beta, rsOverR, earthPerShip } = currentFactors();
          shipSec += dt;
          earthSec += dt * earthPerShip;
          shipClock.textContent = fmtClock(shipSec);
          earthClock.textContent = fmtClock(earthSec);
          drawWell(beta, rsOverR, earthPerShip);
          requestAnimationFrame(tick);
        }

        updateMath();
        requestAnimationFrame(tick);
    """.trimIndent()
}
