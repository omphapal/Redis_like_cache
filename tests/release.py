"""Isolated, cross-platform packaged release acceptance checks. No external database."""
from pathlib import Path
import os, secrets, socket, subprocess, tempfile, time, uuid

root = Path(__file__).resolve().parents[1]
server = ["java","-Xmx256m","-jar",str(root/"dist/omcache-server.jar")]
cli = ["java","-Xmx96m","-jar",str(root/"dist/omcache-cli.jar")]
env = {**os.environ, "OMCACHE_PASSWORD":secrets.token_hex(32), "OMCACHE_USER":"default"}

def command(port,*args,stdin=None,auth=True):
    cmd=cli+["--port",str(port)]+(["--auth"] if auth else [])+list(args)
    r=subprocess.run(cmd,env=env,input=stdin,text=True,capture_output=True,timeout=12)
    if auth and r.returncode: raise AssertionError(r.stderr)
    return r.stdout.strip()

def start(tmp):
    with socket.socket() as probe:
        probe.bind(("127.0.0.1",0))
        port=probe.getsockname()[1]
    p=subprocess.Popen(server+["--data","data","--aof","--auth","--port",str(port)],
                       cwd=tmp,env=env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True)
    for _ in range(100):
        if p.poll() is not None:raise RuntimeError(p.stdout.read())
        try:
            with socket.create_connection(("127.0.0.1",port),.2):return p,port
        except OSError:time.sleep(.05)
    p.kill();p.wait();raise TimeoutError()

def verify():
    with tempfile.TemporaryDirectory() as tmp:
        key="demo:"+uuid.uuid4().hex
        proc,port=start(tmp)
        try:
            with socket.create_connection(("127.0.0.1",port),2) as raw:
                raw.sendall(b"*1\r\n$4\r\nPING\r\n")
                assert raw.makefile("rb").readline().startswith(b"-NOAUTH")
            assert command(port,"PING")=="PONG"
            assert command(port,"SET",key,"before")=="OK"
            assert command(port,"SAVE")=="OK"
            result=command(port,stdin=f"MULTI\nSET {key} after\nSET marker active PX 300\nEXEC\n")
            assert result.count("QUEUED")==2,result
            assert command(port,"GET",key)=='"after"'
            assert command(port,"OM.LIMIT","budget","FIXED","1","60000").startswith("[(integer) 1,")
        finally:
            proc.kill();proc.wait()
        time.sleep(.35)
        journal=next((Path(tmp)/"data").glob("journal-*.aof"))
        size=journal.stat().st_size
        with journal.open("ab") as file:file.write(b"\x00\x00\x01")
        proc,port=start(tmp)
        try:
            assert journal.stat().st_size==size
            assert command(port,"GET",key)=='"after"'
            assert command(port,"PTTL","marker")=="(integer) -2"
            assert command(port,"OM.LIMIT","budget","FIXED","1","60000").startswith("[(integer) 0,")
            print("AUTH, snapshot, acknowledged EXEC after hard kill, torn tail repair, limiter and expiry passed")
        finally:
            proc.terminate();proc.wait(timeout=10)

if __name__=="__main__":verify()
