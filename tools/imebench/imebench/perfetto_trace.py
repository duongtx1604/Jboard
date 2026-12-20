"""Optional Perfetto capture of one typing phase + main-thread analysis (needs `pip install perfetto` on the host)."""
from __future__ import annotations

import statistics
import subprocess
import time
from pathlib import Path

from . import keyboards
from .device import Device

CONFIG = """buffers { size_kb: 65536 fill_policy: RING_BUFFER }
data_sources { config { name: "linux.ftrace" ftrace_config {
  ftrace_events: "sched/sched_switch" ftrace_events: "sched/sched_waking"
  ftrace_events: "binder/binder_transaction" ftrace_events: "binder/binder_transaction_received"
  atrace_categories: "view" atrace_categories: "input" atrace_categories: "gfx" atrace_categories: "am"
  atrace_categories: "wm" atrace_categories: "dalvik" atrace_categories: "binder_driver" atrace_apps: "*" } } }
data_sources { config { name: "linux.process_stats" } }
duration_ms: %d
"""


def capture(d: Device, keyboard: str, out: str, suite_args: dict | None = None, seconds: int = 40) -> str:
    _, ime, pkg = keyboards.resolve(keyboard)
    d.set_ime(ime); d.wake()
    remote = "/data/misc/perfetto-traces/imebench.pftrace"
    subprocess.run(d._cmd("shell", f"perfetto --txt -c - -o {remote} --background"), input=CONFIG % (seconds * 1000), text=True, capture_output=True)
    time.sleep(2)
    d.instrument(**(suite_args or {"phase": "type", "set": "sentences", "sigma": "0"}), tag="trace_phase")
    time.sleep(max(0, seconds - 10))
    d.run("pull", remote, out, check=True)
    d.sh(f"rm -f {remote}")
    return out


def analyze(trace: str, package: str) -> dict:
    from perfetto.trace_processor import TraceProcessor  # optional dependency
    tp = TraceProcessor(trace=trace); q = lambda s: list(tp.query(s))
    try:
        r0 = q(f"select utid from thread join process using(upid) where process.name='{package}' and thread.tid=process.pid")[0]
        ev = q(f"select s.id, s.ts, s.dur from slice s join thread_track tt on s.track_id=tt.id where tt.utid={r0.utid} and s.name like 'deliverInputEvent%'")
        d = sorted(e.dur / 1e6 for e in ev)
        st: dict = {}; sync: dict = {}
        for e in ev:
            for t in q(f"select state, sum(min(ts+dur,{e.ts + e.dur}) - max(ts,{e.ts})) d from thread_state where utid={r0.utid} and ts < {e.ts + e.dur} and ts+dur > {e.ts} group by state"):
                st[t.state] = st.get(t.state, 0) + t.d / 1e6
            for b in q(f"""select s.dur, (select p.name from flow f join slice rs on f.slice_in=rs.id join thread_track t2 on rs.track_id=t2.id join thread using(utid) join process p using(upid) where f.slice_out=s.id) dst from descendant_slice({e.id}) s where s.name='binder transaction'"""):
                a = sync.setdefault(b.dst or "?", [0, 0.0]); a[0] += 1; a[1] += b.dur / 1e6
        n = max(1, len(d))
        return {"touchEvents": len(d), "p50": statistics.median(d) if d else None, "p90": d[int(len(d) * .9)] if d else None,
                "p99": d[int(len(d) * .99)] if d else None, "over16msPct": 100 * sum(x > 16 for x in d) / n,
                "mainThreadStateMsPerEvent": {k: v / n for k, v in st.items()},
                "syncBinderPerEvent": {k: {"calls": v[0] / n, "ms": v[1] / n} for k, v in sync.items()}}
    finally:
        tp.close()
