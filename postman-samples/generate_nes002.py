import hashlib
from pathlib import Path

package_no = "500000002312920261113000000070"
face_amount = "9936.00"
subrange = "000000000001,000000993600"
msg_id = "100596000023129202611131615000001"
cre_dt_tm = "2026-11-13T16:15:00"
business_date = "2026-11-13"

body = (
    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
    "<Document><MainBody>"
    f"<MsgId><Id>{msg_id}</Id><CreDtTm>{cre_dt_tm}</CreDtTm></MsgId>"
    "<DwrInf><AppBrId>100596</AppBrId><NoDrtPtcptInf>"
    "<Name>对接账户1</Name><SocCode>HH1000000111002000</SocCode><DistTp>DT02</DistTp>"
    "<BrAcctInf><AcctName>对接账户1</AcctName><Acct>10000100001</Acct><OpenBrId>000023129</OpenBrId></BrAcctInf>"
    "</NoDrtPtcptInf></DwrInf>"
    "<SgntrMk><PrxySgntr>PS01</PrxySgntr><PtcptSgntr>1</PtcptSgntr></SgntrMk>"
    f"<DraftBasicInf><CdNo>{package_no}</CdNo><CdRange>{subrange}</CdRange>"
    f"<CdAmt Ccy=\"CNY\">{face_amount}</CdAmt><StdAmt Ccy=\"CNY\">0.01</StdAmt></DraftBasicInf>"
    f"<BusiInf><Dt>{business_date}</Dt><BusiCategory>BC02</BusiCategory>"
    "<UcondlConsgnmtMrk>CC00</UcondlConsgnmtMrk></BusiInf>"
    "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
)
body_bytes = body.encode("utf-8")
sha = hashlib.sha256(body_bytes).hexdigest().upper()
header = (
    "{H:" + "001" + "100596" + "000000" + "100596" + "100598"
    + "20261113" + "161500" + "NES.002.001".ljust(20)
    + "20261113000000000003" + "00000000000000000000" + "U3N"
    + f"{len(body_bytes):08d}" + sha + "00" + "       " + "}\r\n"
)
header_bytes = header.encode("ascii")
assert len(header_bytes) == 191, len(header_bytes)
payload = header_bytes + body_bytes
out = Path(__file__).resolve().parent
(out / "NES002-500000002312920261113000000070.bin").write_bytes(payload)
(out / "NES002-500000002312920261113000000070.xml").write_text(body + "\n", encoding="utf-8")
(out / "NES002-500000002312920261113000000070.txt").write_bytes(payload)
print("header_len", len(header_bytes), "body_len", len(body_bytes), "total", len(payload))
print("sha", sha)
print("msg_id", msg_id)
print("header_repr", repr(header))
