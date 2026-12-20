import sys, statistics
from perfetto.trace_processor import TraceProcessor
tp = TraceProcessor(trace=sys.argv[1]); q = lambda s: list(tp.query(s))
r0 = q("select utid, upid from thread join process using(upid) where process.name='com.jboard.keyboard' and thread.tid=process.pid")[0]
ev = q(f"""select s.id, s.ts, s.dur from slice s join thread_track tt on s.track_id=tt.id where tt.utid={r0.utid} and s.name like 'deliverInputEvent%'""")
st = {}; sync = {}; n = 0
for e in ev:
    n += 1
    for t in q(f"""select state, sum(min(ts+dur,{e.ts+e.dur}) - max(ts,{e.ts})) d from thread_state where utid={r0.utid} and ts < {e.ts+e.dur} and ts+dur > {e.ts} group by state"""):
        st[t.state] = st.get(t.state, 0) + t.d/1e6
    for b in q(f"""select s.dur, (select p.name from flow f join slice rs on f.slice_in=rs.id join thread_track t2 on rs.track_id=t2.id join thread using(utid) join process p using(upid) where f.slice_out=s.id) dst
        from descendant_slice({e.id}) s where s.name='binder transaction'"""):
        a = sync.setdefault(b.dst, [0, 0.0]); a[0] += 1; a[1] += b.dur/1e6
print(f"{n} touch events; main-thread state per event (ms):", {k: round(v/n, 2) for k, v in sorted(st.items(), key=lambda x: -x[1])})
print("sync binder per event:", {k: (v[0], round(v[1]/n, 2)) for k, v in sorted(sync.items(), key=lambda x: -x[1][1])})
