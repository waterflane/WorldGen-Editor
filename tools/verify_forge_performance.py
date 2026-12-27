"""Measure warmed exact tiles, cached requests, cancellation and native process memory."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import argparse,ctypes,json,statistics,time,urllib.request,urllib.error,uuid
ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--url',default='http://127.0.0.1:8890');parser.add_argument('--profile',default='supported-combined');args=parser.parse_args();BASE=args.url.rstrip('/')+'/api/'
def call(path,body=None):
    url=BASE+path+('' if body is not None else ('&' if '?' in path else '?')+'target=forge-1.20.1')
    if body is not None:body={**body,'target':'forge-1.20.1'}
    request=urllib.request.Request(url,json.dumps(body).encode() if body is not None else None,{'Content-Type':'application/json'})
    try:
        with urllib.request.urlopen(request,timeout=180) as response:return response.status,json.load(response)
    except urllib.error.HTTPError as error:return error.code,json.load(error)
def ok(path,body=None):
    status,value=call(path,body);assert status==200,(status,value);return value
if __name__=='__main__':
    config={'generation_version':5,'entries':[{'x':0,'z':0,'radius':512,'coast':{'beach_width_blocks':16,'shallow_ocean_width_blocks':128}}]}
    session=ok('session',{'profile':args.profile,'seed':'8743','generation_version':5,'coast_revision':3,'config':config});client='performance-'+str(uuid.uuid4());serial=session['request_base']
    base={'profile':args.profile,'session':session['session'],'client':client,'request':serial,'size':8,'step':128,'height_mode':'surface','include_heights':True}
    timings=[]
    for n in range(4):
        query={**base,'x':-512+n*13,'z':-512+n*17};start=time.perf_counter();ok('tile',query);timings.append(round((time.perf_counter()-start)*1000,2))
    start=time.perf_counter();ok('tile',query);cached=round((time.perf_counter()-start)*1000,2)
    cancellation=[]
    for n in range(3):
        query={**base,'request':serial+2*n+1,'x':-900+n*11,'z':-900+n*19,'size':32,'step':16}
        with ThreadPoolExecutor(max_workers=1) as pool:
            running=pool.submit(call,'tile',query);time.sleep(.03);start=time.perf_counter();ok('cancel',{**query,'request':query['request']+1});status,value=running.result();elapsed=round((time.perf_counter()-start)*1000,2)
            assert status==409 and value.get('cancelled'),value;cancellation.append(elapsed)
    runtime=ok('profiles/runtime');assert runtime['heap_limit_mib']==2048,runtime
    class Counters(ctypes.Structure):
        _fields_=[('cb',ctypes.c_ulong),('PageFaultCount',ctypes.c_ulong)]+[(name,ctypes.c_size_t) for name in ['PeakWorkingSetSize','WorkingSetSize','QuotaPeakPagedPoolUsage','QuotaPagedPoolUsage','QuotaPeakNonPagedPoolUsage','QuotaNonPagedPoolUsage','PagefileUsage','PeakPagefileUsage','PrivateUsage']]
    kernel=ctypes.WinDLL('kernel32',use_last_error=True);kernel.OpenProcess.restype=ctypes.c_void_p;kernel.CloseHandle.argtypes=[ctypes.c_void_p]
    psapi=ctypes.WinDLL('psapi',use_last_error=True);psapi.GetProcessMemoryInfo.argtypes=[ctypes.c_void_p,ctypes.c_void_p,ctypes.c_ulong]
    process=kernel.OpenProcess(0x410,False,runtime['pid']);assert process,ctypes.get_last_error();memory=Counters();memory.cb=ctypes.sizeof(memory)
    try:assert psapi.GetProcessMemoryInfo(process,ctypes.byref(memory),memory.cb),ctypes.get_last_error()
    finally:kernel.CloseHandle(process)
    result={'profile':args.profile,'first_coarse_tile_ms':timings[0],'uncached_coarse_tiles_ms':timings,'median_coarse_ms':statistics.median(timings),'cached_ms':cached,'cancellation_ms':cancellation,'heap_limit_mib':runtime['heap_limit_mib'],'heap_used_mib':runtime['heap_used_mib'],'working_set_mib':round(memory.WorkingSetSize/1048576,2),'private_bytes_mib':round(memory.PrivateUsage/1048576,2)}
    (ROOT/'build/forge-performance-verification.json').write_text(json.dumps(result,indent=2)+'\n',encoding='utf-8');print(json.dumps(result),flush=True)
    assert timings[0]<1000,'First warmed coarse tile exceeded 1 second'
    assert max(cancellation)<100,'Tile cancellation exceeded 100 ms'
