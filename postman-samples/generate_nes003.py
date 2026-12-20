import hashlib
from pathlib import Path

from lxml import etree

package_no = "500000002312920261113000000070"
face_amount = "9936.00"
subrange = "000000000001,000000993600"
msg_id = "100596000023129202611131840000001"
cre_dt_tm = "2026-11-13T18:40:00"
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
    f"<BusiInf><Dt>{business_date}</Dt><BusiCategory>BC03</BusiCategory>"
    "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
    "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
)
body_bytes = body.encode("utf-8")
sha = hashlib.sha256(body_bytes).hexdigest().upper()
header = (
    "{H:" + "001" + "100596" + "000000" + "100596" + "100597"
    + "20261113" + "184000" + "NES.003.001".ljust(20)
    + "20261113000000000005" + "00000000000000000000" + "U3N"
    + f"{len(body_bytes):08d}" + sha + "00" + "       " + "}\r\n"
)
header_bytes = header.encode("ascii")
assert len(header_bytes) == 191, len(header_bytes)
payload = header_bytes + body_bytes

root = Path(__file__).resolve().parent
schema_path = root.parent / "报文校验文件" / "up" / "NES.003.001.xsd"
schema = etree.XMLSchema(etree.parse(str(schema_path)))
schema.assertValid(etree.fromstring(body_bytes))

(root / "NES003-500000002312920261113000000070.txt").write_bytes(payload)
(root / "NES003-500000002312920261113000000070.xml").write_text(
    body + "\n", encoding="utf-8"
)
print("header_len", len(header_bytes), "body_len", len(body_bytes), "total", len(payload))
print("sha", sha)
print("msg_id", msg_id)
print("header_repr", repr(header))
