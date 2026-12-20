import test from "node:test";
import assert from "node:assert/strict";
import {
  directionLabel,
  directionParts,
  directionText,
} from "../formatters.js";

test("EX_TO_ALL 999999 广播报文格式化为主行「票交所 → 全市场广播」+ 副行「999999」", () => {
  const message = {
    direction: "D",
    logicalDirection: "EX_TO_ALL",
    senderChannelCode: "000000",
    receiverChannelCode: "999999",
    senderParticipantCode: "000000000",
    receiverParticipantCode: "999999",
    senderDisplayName: "票交所仿真",
    receiverDisplayName: "全市场广播",
    senderShortName: "票交所仿真",
    receiverShortName: "全市场广播",
  };
  const parts = directionParts(message);
  assert.equal(parts.primary, "票交所 → 全市场广播");
  assert.equal(parts.secondary, "999999");
  assert.equal(parts.full, "票交所 → 全市场广播（999999）");
  assert.equal(parts.title, "发送：票交所（000000）\n接收：全市场广播（999999）");
  assert.equal(directionText(message), "票交所 → 全市场广播（999999）");
  assert.equal(directionLabel(message), "票交所 → 全市场广播");
});

test("缺失 logicalDirection 的下行 999999 广播报文同样翻译为全市场广播", () => {
  const message = {
    direction: "D",
    senderChannelCode: "000000",
    receiverChannelCode: "999999",
    receiverDisplayName: "999999",
  };
  const parts = directionParts(message);
  assert.equal(parts.primary, "票交所 → 全市场广播");
  assert.equal(parts.secondary, "999999");
});

test("EX_TO_ALL 枚举值与普通下行/上行方向保持正确翻译", () => {
  assert.equal(directionLabel("EX_TO_ALL"), "票交所 → 全市场广播");

  const normalDownlink = directionParts({
    direction: "D",
    logicalDirection: "EX_TO_EXT",
    senderChannelCode: "000000",
    receiverChannelCode: "109982",
    receiverShortName: "新衡银行总营",
    receiverDisplayName: "新衡银行总营",
  });
  assert.equal(normalDownlink.primary, "票交所 → 109982");
  assert.equal(normalDownlink.secondary, "新衡银行总营");

  const normalUplink = directionParts({
    direction: "U",
    logicalDirection: "A_TO_EX",
    senderChannelCode: "100000",
    receiverChannelCode: "000000",
    senderShortName: "华东商行A",
    senderDisplayName: "华东商行A",
  });
  assert.equal(normalUplink.primary, "100000 → 票交所");
  assert.equal(normalUplink.secondary, "华东商行A");
});
