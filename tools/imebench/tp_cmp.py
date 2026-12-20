import sys, statistics
from perfetto.trace_processor import TraceProcessor
for path in sys.argv[1:]:
    tp = TraceProcessor(trace=path); q = lambda s: list(tp.query(s))
    utid = q("select utid from thread join process using(upid) where process.name='com.jboard.keyboard' and thread.tid=process.pid")[0].utid
    d = [r.dur/1e6 for r in q(f"""select s.dur from slice s join thread_track tt on s.track_id=tt.id where tt.utid={utid} and s.name like 'deliverInputEvent%'""")]
    b = q(f"""select count(*) n, sum(s.dur)/1e6 t from slice s join thread_track tt on s.track_id=tt.id where tt.utid={utid} and s.name='binder transaction async'""")[0]
    d.sort()
    print(f"{path.split('/')[-1]}: touch events n={len(d)} p50={statistics.median(d):.1f}ms p90={d[int(len(d)*.9)]:.1f}ms p99={d[int(len(d)*.99)]:.1f}ms >16ms={sum(x>16 for x in d)} ({100*sum(x>16 for x in d)/len(d):.0f}%) | async binder from main: {b.n}")
    tp.close()
