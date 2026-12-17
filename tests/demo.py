"""First release gate with an actual CLI process and a real Studio session."""
from studio_fixture import fixture, JAR
import subprocess,time,uuid
from playwright.sync_api import expect

with fixture() as (server,browser):
    page=browser.new_page(viewport={"width":1366,"height":768})
    server.login(page)
    cli=["java","-jar",str(JAR.parent/"omcache-cli.jar"),"--port",str(server.port)]
    def issue(*lines):
        return subprocess.check_output(cli,input="\n".join(lines)+"\n",text=True,timeout=10).splitlines()
    key="demo:om:profile:"+uuid.uuid4().hex[:10]
    lines=["PING",f'SET {key} "Omkar Phapal" PX 30000',f"GET {key}",f"PTTL {key}",f"TYPE {key}","SCAN 0 MATCH demo:* COUNT 50"]
    results=issue(*lines)
    for q,r in zip(lines,results,strict=True):print(q,"=>",r,flush=True)
    assert results[:3]==["PONG","OK",'"Omkar Phapal"'] and results[4]=="string"
    assert 0<int(results[3].split()[-1])<=30000 and results[5]=='["0", ["'+key+'"]]'
    page.get_by_label("Search keys").fill(key)
    page.get_by_role("button",name=key,exact=True).click()
    expect(page.locator("aside pre")).to_have_text("Omkar Phapal")
    page.get_by_role("button",name="Hex",exact=True).click()
    expect(page.locator("aside pre")).to_have_text("4f 6d 6b 61 72 20 50 68 61 70 61 6c")
    expect(page.locator("aside strong")).to_have_text("expired",timeout=36000)
    assert issue(f"GET {key}",f"PTTL {key}")==["(nil)","(integer) -2"]
    assert issue(f"SET {key} old PX 300",f"SET {key} replacement")==["OK","OK"]
    time.sleep(.45)
    assert issue(f"GET {key}",f"PTTL {key}")==['"replacement"','(integer) -1']
    print("CLI to Studio, live expiry and replacement passed")
