import sys
from perfetto.trace_processor import TraceProcessor
tp = TraceProcessor(trace=sys.argv[1]); q = lambda s: list(tp.query(s))
utid = q("select utid from thread join process using(upid) where process.name='com.jboard.keyboard' and thread.tid=process.pid")[0].utid
slow = q(f"""select s.id, s.ts, s.dur from slice s join thread_track tt on s.track_id=tt.id
   where tt.utid={utid} and s.name like 'deliverInputEvent%' order by s.dur desc""")
import statistics
durs=[r.dur/1e6 for r in slow]
print(f"touch events on main thread: n={len(durs)} p50={statistics.median(durs):.1f}ms p90={sorted(durs)[int(len(durs)*.9)]:.1f}ms >16ms: {sum(d>16 for d in durs)}")
agg={}; st={}
for r in slow[:25]:
    for c in q(f"""select name, dur from descendant_slice({r.id})"""):
        a=agg.setdefault(c.name[:70],[0,0.0]); a[0]+=1; a[1]+=c.dur/1e6
    for t in q(f"""select state, sum(dur) d from thread_state where utid={utid} and ts < {r.ts + r.dur} and ts + dur > {r.ts} group by state"""):
        st[t.state]=st.get(t.state,0)+t.d/1e6
print("\n-- inside the 25 slowest touch events: descendant slices (count, total ms) --")
for k,(n,t) in sorted(agg.items(), key=lambda x:-x[1][1])[:20]: print(f"  {t:7.1f}ms n={n:3d}  {k}")
print("\n-- thread state during those 25 events (ms) --", {k: round(v,1) for k,v in st.items()})
# binder destinations from main thread within slow events
print("\n-- binder transactions inside slow events: destination process --")
dest={}
for r in slow[:25]:
    for b in q(f"""select s.dur, (select p.name from flow f join slice rs on f.slice_in=rs.id join thread_track t2 on rs.track_id=t2.id join thread using(utid) join process p using(upid) where f.slice_out=s.id) as dst
        from descendant_slice({r.id}) s where s.name='binder transaction'"""):
        d=dest.setdefault(b.dst,[0,0.0]); d[0]+=1; d[1]+=b.dur/1e6
for k,(n,t) in sorted(dest.items(), key=lambda x:-x[1][1]): print(f"  {k}: n={n} total={t:.1f}ms")
