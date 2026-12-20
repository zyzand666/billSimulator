import hashlib
from pathlib import Path

from lxml import etree

package_no = "500000002312920261114000000010"
face_amount = "9940.00"
standard_amount = "0.01"
subrange = "000000000001,000000994000"
msg_id = "100597" + "000023229" + "20261114" + "174500" + "000001"
cre_dt_tm = "2026-11-14T17:45:00"
business_date = "2026-11-14"

# 当前持票人：100597 / 跨渠道账户1 / 20000100001
endorser = {
    "channel": "100597",
    "name": "跨渠道账户1",
    "soc_code": "HH1000000111003000",
    "account": "20000100001",
    "open_bank": "000023229",
}
# 被背书人：100596 / 对接账户2 / 10000100002
endorsee = {
    "channel": "100596",
    "name": "对接账户2",
    "soc_code": "HH1000000111002001",
    "account": "10000100002",
    "open_bank": "000023130",
}


def participant(party):
    return (
        f"<AppBrId>{party['channel']}</AppBrId>"
        "<NoDrtPtcptInf>"
        f"<Name>{party['name']}</Name>"
        f"<SocCode>{party['soc_code']}</SocCode>"
        "<DistTp>DT02</DistTp>"
        "<BrAcctInf>"
        f"<AcctName>{party['name']}</AcctName>"
        f"<Acct>{party['account']}</Acct>"
        f"<OpenBrId>{party['open_bank']}</OpenBrId>"
        "</BrAcctInf>"
        "</NoDrtPtcptInf>"
    )


body = (
    "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
    "<Document><MainBody>"
    f"<MsgId><Id>{msg_id}</Id><CreDtTm>{cre_dt_tm}</CreDtTm></MsgId>"
    f"<BedInf>{participant(endorser)}</BedInf>"
    "<SgntrMk><PrxySgntr>PS00</PrxySgntr></SgntrMk>"
    f"<DraftBasicInf><CdNo>{package_no}</CdNo><CdRange>{subrange}</CdRange>"
    f"<CdAmt Ccy=\"CNY\">{face_amount}</CdAmt>"
    f"<StdAmt Ccy=\"CNY\">{standard_amount}</StdAmt></DraftBasicInf>"
    f"<BusiInf><Dt>{business_date}</Dt><BusiCategory>BC07</BusiCategory>"
    "<BnedMtmrkInf><BnedMtmrk>EM00</BnedMtmrk></BnedMtmrkInf></BusiInf>"
    f"<BBedInf>{participant(endorsee)}</BBedInf>"
    "</MainBody><PtcptSgntr>SIMULATED</PtcptSgntr></Document>"
)

body_bytes = body.encode("utf-8")
sha = hashlib.sha256(body_bytes).hexdigest()

header = (
    "{H:" + "001" + "100597" + "000000" + "100597" + "100596"
    + "20261114" + "174500" + "NES.006.001".ljust(20)
    + msg_id[-20:] + "00000000000000000000" + "U3N"
    + f"{len(body_bytes):08d}" + sha + "00" + "       " + "}\r\n"
)
header_bytes = header.encode("ascii")
assert len(header_bytes) == 191, len(header_bytes)

payload = header_bytes + body_bytes

root = Path(__file__).resolve().parent
schema_path = root.parent / "报文校验文件" / "up" / "NES.006.001.xsd"
schema = etree.XMLSchema(etree.parse(str(schema_path)))
schema.assertValid(etree.fromstring(body_bytes))

output = root / "NES006-500000002312920261114000000010.txt"
output.write_bytes(payload)
(root / "NES006-500000002312920261114000000010.xml").write_text(body + "\n", encoding="utf-8")

print("header_len", len(header_bytes), "body_len", len(body_bytes), "total", len(payload))
print("sha", sha)
print("msg_id", msg_id)
print("transport_message_id", msg_id[-20:])
