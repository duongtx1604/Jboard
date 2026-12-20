import sys
from perfetto.trace_processor import TraceProcessor
tp = TraceProcessor(trace=sys.argv[1])
proc = sys.argv[2]
q = lambda s: list(tp.query(s))
main = q(f"select utid, thread.tid, process.pid from thread join process using(upid) where process.name='{proc}' and thread.tid=process.pid")
if not main: sys.exit("no main thread for " + proc)
utid = main[0].utid
print("main utid", utid, "pid", main[0].pid)
print("\n-- top slices on main thread (by total time) --")
for r in q(f"""select s.name, count(*) n, sum(s.dur)/1e6 total_ms, max(s.dur)/1e6 max_ms, avg(s.dur)/1e6 avg_ms
   from slice s join thread_track tt on s.track_id=tt.id where tt.utid={utid} and s.depth=0
   group by s.name order by total_ms desc limit 15"""):
    print(f"  {r.name[:60]:60s} n={r.n:5d} total={r.total_ms:8.1f}ms max={r.max_ms:6.2f} avg={r.avg_ms:5.2f}")
print("\n-- main-thread slices > 8 ms (any depth), top 20 --")
for r in q(f"""select s.name, s.dur/1e6 ms, s.depth from slice s join thread_track tt on s.track_id=tt.id
   where tt.utid={utid} and s.dur > 8e6 order by s.dur desc limit 20"""):
    print(f"  {r.ms:6.2f}ms d{r.depth} {r.name[:90]}")
print("\n-- thread state on main thread --")
for r in q(f"select state, sum(dur)/1e6 ms, count(*) n from thread_state where utid={utid} group by state order by ms desc"):
    print(f"  {r.state:6s} {r.ms:9.1f}ms n={r.n}")
print("\n-- binder transactions from main thread --")
for r in q(f"""select s.name, count(*) n, sum(s.dur)/1e6 total, max(s.dur)/1e6 mx from slice s join thread_track tt on s.track_id=tt.id
   where tt.utid={utid} and s.name like 'binder%' group by s.name order by total desc limit 8"""):
    print(f"  {r.name[:50]:50s} n={r.n} total={r.total:.1f}ms max={r.mx:.2f}ms")
