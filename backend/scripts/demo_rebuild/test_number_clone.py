"""Concurrent SQL allocation test. Supply a fresh test day; clone guard always applies."""
import argparse
from concurrent.futures import ThreadPoolExecutor
import json
from pathlib import Path
from clone_sql import reserve,request_key,void_reservation


def test(day):
    def allocate(n):return reserve('ENCOUNTER',day,0,request_key('NUMBER03:'+day+':'+str(n)),request_key('payload:'+str(n)))
    with ThreadPoolExecutor(max_workers=8) as pool:results=list(pool.map(allocate,range(24)))
    assert sorted(r[1] for r in results)==list(range(1,25)) and all(not r[2] for r in results)
    assert allocate(0)[2]
    void_reservation(results[1][0])
    try:allocate(1);raise AssertionError('VOID number reused')
    except ValueError:pass
    assert allocate(100)[1]==25
    try:
        reserve('LAB',day,949,request_key('NUMBER03:'+day+':0'),request_key('payload:0'))
        raise AssertionError('Request reused in another scope')
    except ValueError:pass
    for room in (949,948):
        key=request_key('LAB03:'+day+':'+str(room))
        assert reserve('LAB',day,room,key,key)[1]==1
    r={'concurrent24UniqueSequential':'PASS','replay':'PASS','voidNeverReused':'PASS',
       'crossScopeReplayRejected':'PASS','labPerRoomStarts1':'PASS','scope':'ISOLATED_CLONE_ONLY','testBusinessDay':day}
    Path('backend/target/demo-rebuild03-number-tests.json').write_text(json.dumps(r,indent=2),encoding='utf-8')
    print(json.dumps(r))


if __name__=='__main__':
    p=argparse.ArgumentParser();p.add_argument('--day',required=True)
    test(p.parse_args().day)
