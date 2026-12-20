import hashlib
from pathlib import Path

msg_id = "100596000023129202611131610000001"
cre_dt_tm = "2026-11-13T16:10:00"
issue_date = "2026-11-13"
due_date = "2027-05-12"

body = (
    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
    "<Document><MainBody>"
    f"<MsgId><Id>{msg_id}</Id><CreDtTm>{cre_dt_tm}</CreDtTm></MsgId>"
    "<DwrInf><AppBrId>100596</AppBrId><NoDrtPtcptInf>"
    "<Name>对接账户1</Name><SocCode>HH1000000111002000</SocCode><DistTp>DT02</DistTp>"
    "<BrAcctInf><AcctName>对接账户1</AcctName><Acct>10000100001</Acct><OpenBrId>000023129</OpenBrId></BrAcctInf>"
    "</NoDrtPtcptInf></DwrInf>"
    "<SgntrMk><PrxySgntr>PS01</PrxySgntr><PtcptSgntr>1</PtcptSgntr></SgntrMk>"
    "<BusiInf><Dt>2026-11-13</Dt><BusiCategory>BC01</BusiCategory>"
    "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf><CdSplit>1</CdSplit></BusiInf>"
    "<DraftBasicInf><CdAmt Ccy=\"CNY\">1000.00</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
    "<DraftInf><CdMedia>ME02</CdMedia><CdType>AC01</CdType><CdSource>CS01</CdSource>"
    f"<IssDt>{issue_date}</IssDt><DueDt>{due_date}</DueDt></DraftInf>"
    "<AcptPsnInf><AppBrId>100598</AppBrId><DrtPtcptInf><PtcptId>000023329</PtcptId></DrtPtcptInf></AcptPsnInf>"
    "<PyeeInf><AppBrId>100597</AppBrId><NoDrtPtcptInf>"
    "<Name>跨渠道账户1</Name><SocCode>HH1000000111003000</SocCode><DistTp>DT02</DistTp>"
    "<BrAcctInf><AcctName>跨渠道账户1</AcctName><Acct>20000100001</Acct><OpenBrId>000023229</OpenBrId></BrAcctInf>"
    "</NoDrtPtcptInf></PyeeInf>"
    "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
)
body_bytes = body.encode("utf-8")
sha = hashlib.sha256(body_bytes).hexdigest().upper()
header = (
    "{H:" + "001" + "100596" + "000000" + "100596" + "100598"
    + "20261113" + "161000" + "NES.001.001".ljust(20)
    + "20261113000000000002" + "00000000000000000000" + "U3N"
    + f"{len(body_bytes):08d}" + sha + "00" + "       " + "}\r\n"
)
header_bytes = header.encode("ascii")
assert len(header_bytes) == 191, len(header_bytes)
payload = header_bytes + body_bytes
out = Path(__file__).resolve().parent
(out / "NES001-100596-to-100597-100598.bin").write_bytes(payload)
(out / "NES001-100596-to-100597-100598.xml").write_text(body + "\n", encoding="utf-8")
(out / "NES001-100596-to-100597-100598.txt").write_bytes(payload)
print("header_len", len(header_bytes), "body_len", len(body_bytes), "total", len(payload))
print("sha", sha)
print("msg_id", msg_id)
print("header_repr", repr(header))
