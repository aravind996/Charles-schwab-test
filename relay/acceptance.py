"""Run against a disposable Relay instance with both role keys configured."""
import json, os, time
from urllib.request import Request, urlopen
from urllib.error import HTTPError
engineer, reviewer = os.environ["RELAY_ENGINEER"], os.environ["RELAY_REVIEWER"]
def call(path, body=None, key=engineer, expected=200):
    req = Request("http://127.0.0.1:8080"+path, None if body is None else json.dumps(body).encode(),
                  {"Authorization":"Bearer "+key, "Content-Type":"application/json"})
    try:
        with urlopen(req,timeout=30) as response:
            assert response.status==expected
            return json.load(response)
    except HTTPError as exc:
        if exc.code!=expected: raise
call("/metrics",key="",expected=401)
run=call("/runs",{"spec":"Expire in 3 days and allow only example.org"})
base="/runs/"+run["id"]+"/"
call(base+"approve",{},expected=403)
assert call(base+"approve",{},reviewer)["state"]=="REVIEW"
call(base+"release",{},expected=403)
assert call(base+"release",{},reviewer)["state"]=="RELEASED"
try:
    call("/links",{"url":"https://example.net"},expected=400)
    link=call("/links",{"url":"https://example.org/demo"})
    assert link["days"]==3
    from http.client import HTTPConnection
    conn=HTTPConnection("127.0.0.1",8080,timeout=10)
    conn.request("GET",link["path"])
    response=conn.getresponse()
    assert response.status==302 and response.getheader("Location")=="https://example.org/demo"
    conn.close()
    for _ in range(45):
        if call("/links/"+link["code"]+"/stats")["clicks"]==1: break
        time.sleep(1)
    else: raise AssertionError("Analytics did not converge")
finally:
    assert call(base+"rollback",{},reviewer)["state"]=="ROLLED_BACK"
print("PASS role separation, live code, host restriction, expiry, redirect, analytics and rollback")
