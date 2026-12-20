import test from "node:test";
import assert from "node:assert/strict";
import {
  analyzeCryptoArtifact,
  bytesToHex,
  canInspectCryptoTag,
  findDeepestNodeForByte,
  hexToBytes,
  sha256Hex,
  sm3Hex,
  verifySm2CurvePoint,
  verifySm2SignatureScalars,
} from "../cryptoAsn1Xray.js";

// GM/T 0003-2012 sm2p256v1 标准基点 G
const SM2_GX =
  "32C4AE2C1F1981195F9904466A39C9948FE30BBFF2660BE1715A4589334C74C7";
const SM2_GY =
  "BC3736A2F4F6779C59BDCEE36B692153D0A9877CC62A474002DF32E52139F0A0";

// 构造合法 DER 工具
function derLen(len) {
  if (len < 0x80) return [len];
  if (len < 0x100) return [0x81, len];
  return [0x82, (len >> 8) & 0xff, len & 0xff];
}
function derTlv(tag, payload) {
  const arr = Array.from(payload);
  return Uint8Array.from([tag, ...derLen(arr.length), ...arr]);
}
function concatBytes(...chunks) {
  const total = chunks.reduce((acc, c) => acc + c.length, 0);
  const out = new Uint8Array(total);
  let pos = 0;
  for (const c of chunks) {
    out.set(c, pos);
    pos += c.length;
  }
  return out;
}
function toBase64(bytes) {
  return Buffer.from(bytes).toString("base64");
}

test("SM3 matches official GM/T 0004-2012 standard test vectors", () => {
  assert.equal(
    sm3Hex("abc", false),
    "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
  );
  assert.equal(
    sm3Hex("abcd".repeat(16), false),
    "debe9ff92275b8a138604889c18e5a4d6fdb70e5387e5765293dcba39c0c5732",
  );
});

test("SHA-256 matches FIPS 180-4 test vector", () => {
  assert.equal(
    sha256Hex("abc", false),
    "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
  );
});

test("SM2 curve equation & scalar range verifier", () => {
  assert.equal(verifySm2CurvePoint(SM2_GX, SM2_GY), true);
  // 篡改最后一位必失败
  const badGy = `${SM2_GY.slice(0, -1)}1`;
  assert.equal(verifySm2CurvePoint(SM2_GX, badGy), false);

  assert.equal(verifySm2SignatureScalars(SM2_GX, SM2_GY), true);
  assert.equal(verifySm2SignatureScalars("00".repeat(32), SM2_GY), false);
});

test("dissects standard X.509 SM2 SPKI DER HEX public key", () => {
  // 30 59 30 13 06 07 2A8648CE3D0201 06 08 2A811CCF5501822D 03 42 00 04 || GX || GY
  const spkiHex = `3059301306072A8648CE3D020106082A811CCF5501822D03420004${SM2_GX}${SM2_GY}`;
  const res = analyzeCryptoArtifact(spkiHex, { tagName: "CPEPk" });
  assert.equal(res.ok, true);
  assert.equal(res.kind, "SM2_PUBLIC_KEY");
  assert.equal(res.inputEncoding, "HEX");
  assert.equal(res.bytes.length, 91);
  assert.equal(res.publicKey.curveValid, true);
  assert.equal(res.publicKey.pkmCompliant, true);
  assert.equal(res.publicKey.xHex, SM2_GX);
  assert.equal(res.publicKey.yHex, SM2_GY);
  // Reverse lookup a byte inside X coordinate
  const xNode = findDeepestNodeForByte(res.flatNodes, 27 + 5);
  assert.ok(xNode);
  assert.match(xNode.semanticLabel, /X 坐标/);
});

test("dissects SM2 ASN.1 DER naked signature with 0x00 positive sign padding", () => {
  // r starts with 0xBC (>=0x80) so ASN.1 INTEGER prepends 0x00
  const rInt = derTlv(0x02, hexToBytes(`00${SM2_GY}`));
  const sInt = derTlv(0x02, hexToBytes(SM2_GX));
  const seq = derTlv(0x30, concatBytes(rInt, sInt));
  const b64 = toBase64(seq);
  const rawXml = "<Document><MainBody><MsgId><Id>123</Id></MsgId></MainBody><CdesSgntr>" + b64 + "</CdesSgntr></Document>";

  const res = analyzeCryptoArtifact(b64, { tagName: "CdesSgntr", rawXml });
  assert.equal(res.ok, true);
  assert.equal(res.kind, "SM2_DER_SIGNATURE");
  assert.equal(res.signature.rsValid, true);
  assert.equal(res.signature.rHex, SM2_GY);
  assert.equal(res.signature.sHex, SM2_GX);
  assert.equal(res.signature.rRawBytes, 33);
  assert.equal(res.mainBodySm3Hex, sm3Hex("<MainBody><MsgId><Id>123</Id></MsgId></MainBody>", true));
});

test("dissects GM/T 0010 PKCS#7 SignedData with Attached MainBody & SignedAttrs SM3 verification", () => {
  const mainBody = "<MainBody><MsgId><Id>100001000000000202612130000000001</Id></MsgId></MainBody>";
  const mainBodyBytes = Buffer.from(mainBody, "utf8");
  const digestBytes = hexToBytes(sm3Hex(mainBody, true));

  // OIDs
  const oidGmSignedData = derTlv(0x06, hexToBytes("2A811CCF550601040202")); // 1.2.156.10197.6.1.4.2.2
  const oidGmData = derTlv(0x06, hexToBytes("2A811CCF550601040201")); // 1.2.156.10197.6.1.4.2.1
  const oidSm3 = derTlv(0x06, hexToBytes("2A811CCF55018311")); // 1.2.156.10197.1.401
  const oidSm3WithSm2 = derTlv(0x06, hexToBytes("2A811CCF55018375")); // 1.2.156.10197.1.501
  const oidMsgDigest = derTlv(0x06, hexToBytes("2A864886F70D010904")); // 1.2.840.113549.1.9.4
  const oidCn = derTlv(0x06, hexToBytes("550403")); // 2.5.4.3

  // Minimal valid X.509 v3 cert
  const rdnCn = derTlv(0x31, derTlv(0x30, concatBytes(oidCn, derTlv(0x0c, Buffer.from("CPES-EXCHANGE")))));
  const nameSeq = derTlv(0x30, rdnCn);
  const validity = derTlv(
    0x30,
    concatBytes(
      derTlv(0x17, Buffer.from("250101000000Z")),
      derTlv(0x17, Buffer.from("350101000000Z")),
    ),
  );
  const spki = hexToBytes(`3059301306072A8648CE3D020106082A811CCF5501822D03420004${SM2_GX}${SM2_GY}`);
  const algSm3Sm2 = derTlv(0x30, oidSm3WithSm2);
  const serial = derTlv(0x02, hexToBytes("01020304"));
  const tbs = derTlv(
    0x30,
    concatBytes(
      derTlv(0xa0, derTlv(0x02, Uint8Array.from([2]))), // v3
      serial,
      algSm3Sm2,
      nameSeq,
      validity,
      nameSeq,
      spki,
    ),
  );
  const sigDer = derTlv(
    0x30,
    concatBytes(derTlv(0x02, hexToBytes(SM2_GX)), derTlv(0x02, hexToBytes(SM2_GX))),
  );
  const certSigBitStr = derTlv(0x03, concatBytes(Uint8Array.from([0]), sigDer));
  const cert = derTlv(0x30, concatBytes(tbs, algSm3Sm2, certSigBitStr));

  // SignedAttrs with messageDigest
  const msgDigestAttr = derTlv(0x30, concatBytes(oidMsgDigest, derTlv(0x31, derTlv(0x04, digestBytes))));
  const signedAttrs = derTlv(0xa0, msgDigestAttr);
  const signerInfo = derTlv(
    0x30,
    concatBytes(
      derTlv(0x02, Uint8Array.from([1])),
      derTlv(0x30, concatBytes(nameSeq, serial)),
      derTlv(0x30, oidSm3),
      signedAttrs,
      algSm3Sm2,
      derTlv(0x04, sigDer),
    ),
  );

  const encapContent = derTlv(
    0x30,
    concatBytes(oidGmData, derTlv(0xa0, derTlv(0x04, mainBodyBytes))),
  );
  const signedData = derTlv(
    0x30,
    concatBytes(
      derTlv(0x02, Uint8Array.from([1])),
      derTlv(0x31, derTlv(0x30, oidSm3)),
      encapContent,
      derTlv(0xa0, cert),
      derTlv(0x31, signerInfo),
    ),
  );
  const contentInfo = derTlv(0x30, concatBytes(oidGmSignedData, derTlv(0xa0, signedData)));
  const b64 = toBase64(contentInfo);
  const rawXml = `<Document>${mainBody}<PtcptSgntr>${b64}</PtcptSgntr></Document>`;

  const res = analyzeCryptoArtifact(b64, {
    tagName: "PtcptSgntr",
    rawXml,
    businessDate: "2026-12-13",
  });
  assert.equal(res.ok, true);
  assert.equal(res.kind, "PKCS7_SIGNED_DATA");
  assert.equal(res.pkcs7.standard, "GM/T 0010 国密 PKCS#7");
  assert.equal(res.pkcs7.attached, true);
  assert.equal(res.pkcs7.contentMatch.ok, true);
  assert.equal(res.pkcs7.digestCheck.ok, true);
  assert.equal(res.pkcs7.digestCheck.algoName, "SM3");
  assert.equal(res.leafCert.subject, "CN=CPES-EXCHANGE");
  assert.equal(res.leafCert.isSignerLeaf, true);
  assert.equal(res.leafCert.publicKey.curveValid, true);
  assert.equal(res.leafCert.fingerprintSha256, sha256Hex(cert, true));
  assert.equal(res.validity.ok, true);
  assert.equal(res.signature.rsValid, true);
  assert.equal(canInspectCryptoTag("PtcptSgntr", b64), true);
  assert.equal(bytesToHex(hexToBytes("0a0b"), true), "0A0B");
});
