import test from "node:test";
import assert from "node:assert/strict";
import {
  BRANCH_CLASS_OPTIONS,
  TRADER_USER_TYPE_OPTIONS,
  subjectNotificationDialog,
  subjectNotificationPayload,
} from "../businessSubjectNotifications.js";
import {
  ATT_TYPE_OPTIONS,
  buildMem007Payload,
  extractPresetEnterpriseState,
  validateMem006Form,
  validateMem007Form,
} from "../memUplinkValidation.js";

const BUSINESS_DATE = "2026-12-03";

function fieldByName(dialog, name) {
  const f = dialog.fields.find((item) => item.name === name);
  assert.ok(f, `field ${name} should exist`);
  return f;
}

function defaultValuesOf(dialog) {
  const values = {};
  for (const field of dialog.fields) {
    values[field.name] = field.defaultValue ?? "";
  }
  return values;
}

test("P0-1: BRANCH_CLASS_OPTIONS matches CPES Appendix 2 (CDS00005) exactly", () => {
  assert.equal(BRANCH_CLASS_OPTIONS.length, 68);
  const byCode = new Map(BRANCH_CLASS_OPTIONS.map((item) => [item.value, item.label]));
  assert.equal(byCode.get("101"), "101 中国人民银行");
  assert.equal(byCode.get("204"), "204 外资银行");
  assert.equal(byCode.get("205"), "205 城市商业银行");
  assert.equal(byCode.get("206"), "206 农商行和农合行");
  assert.equal(byCode.get("207"), "207 村镇银行");
  assert.equal(byCode.get("208"), "208 农村信用社");
  assert.equal(byCode.get("302"), "302 信托投资公司");
  assert.equal(byCode.get("303"), "303 保险公司");
  assert.equal(byCode.get("304"), "304 证券公司");
  assert.equal(byCode.get("305"), "305 基金公司");
  assert.equal(byCode.get("307"), "307 私募基金公司");
  assert.equal(byCode.get("309"), "309 保险公司的资产管理公司");
  assert.equal(byCode.get("310"), "310 证券公司的资产管理公司");
  assert.equal(byCode.get("311"), "311 基金公司的资产管理公司");
  assert.equal(byCode.get("401"), "401 商业银行理财产品");
  assert.equal(byCode.get("402"), "402 证券公司的资产管理产品");
  assert.equal(byCode.get("406"), "406 基金");
  assert.equal(byCode.get("411"), "411 其他非法人产品");
  assert.equal(byCode.get("504"), "504 基金子公司资管");
  assert.equal(byCode.get("506"), "506 信托资管");
  assert.equal(byCode.get("511"), "511 证券资管公司资管");
  assert.equal(byCode.get("601"), "601 社保基金理事会");
  assert.equal(byCode.get("602"), "602 公积金中心");
  assert.equal(byCode.get("603"), "603 小额贷款公司");
  assert.equal(byCode.get("604"), "604 融资租赁公司");
});

test("P0-2: ATT_TYPE_OPTIONS matches CPES Overview AttTypeCode (FT01-FT10)", () => {
  const byCode = new Map(ATT_TYPE_OPTIONS.map((item) => [item.value, item.primary]));
  assert.equal(ATT_TYPE_OPTIONS.length, 10);
  assert.equal(byCode.get("FT01"), "FT01 营业执照");
  assert.equal(byCode.get("FT02"), "FT02 法定代表人");
  assert.equal(byCode.get("FT03"), "FT03 财务报表");
  assert.equal(byCode.get("FT04"), "FT04 授权经办人");
  assert.equal(byCode.get("FT05"), "FT05 贴现申请人授权委托书");
  assert.equal(byCode.get("FT06"), "FT06 征信信息");
  assert.equal(byCode.get("FT07"), "FT07 其他");
  assert.equal(byCode.get("FT08"), "FT08 企业承诺函");
  assert.equal(byCode.get("FT09"), "FT09 冻结");
  assert.equal(byCode.get("FT10"), "FT10 冻结解除");
});

test("MEM.001: channelType/clearingMode/SettleConfirm linkages and validations", () => {
  const context = {
    targets: [
      {
        channelCode: "100596",
        channelName: "测试银行渠道",
        channelType: "MT01",
        channelStatus: "ST01",
        clearingBankCode: "100596000001",
        clearingMode: "CLE002",
        settlementConfirmation: "1",
        internal: false,
        participantCount: 1,
      },
    ],
    channels: [
      {
        channelCode: "100599",
        channelName: "停用历史银行",
        channelType: "BANK",
        channelStatus: "INACTIVE",
      },
    ],
    branches: [],
  };
  const dialog = subjectNotificationDialog("channel", context, BUSINESS_DATE);
  const channelTypeField = fieldByName(dialog, "channelType");
  const clearingModeField = fieldByName(dialog, "clearingMode");

  // MT01/MT02 不允许选 CLE003
  const mt01Modes = clearingModeField.options({ channelType: "MT01" }).map((o) => o.value);
  assert.deepEqual(mt01Modes, ["CLE001", "CLE002"]);

  // 从 MT01+CLE002+SettleConfirm=1 切到 MT03 资管类，自动切 CLE003 并清空 SettleConfirm 与清算行号
  const toMt03 = channelTypeField.onChange("MT03", {
    clearingMode: "CLE002",
    settlementConfirmation: "1",
  });
  assert.equal(toMt03.clearingMode, "CLE003");
  assert.equal(toMt03.settlementConfirmation, "");
  assert.equal(toMt03.clearingBankCode, "");

  // 校验：6位数字、AT01 重复渠道、AT02 不存在渠道、12位清算行号、18位信用代码
  const base = defaultValuesOf(dialog);
  assert.equal(dialog.validate(base), null);
  assert.match(dialog.validate({ ...base, channelCode: "12345" }), /6 位数字/);
  assert.match(dialog.validate({ ...base, changeType: "AT01" }), /已存在/);
  assert.match(dialog.validate({ ...base, channelCode: "880001", changeType: "AT02" }), /尚未登记/);
  assert.match(dialog.validate({ ...base, clearingBankCode: "123" }), /12 位数字/);
  assert.match(
    dialog.validate({ ...base, channelCode: "880001", changeType: "AT01", channelType: "MT05", socCode: "BAD" }),
    /18 位/,
  );
});

test("MEM.002 & MEM.005: BrTp/BrCorpClss/Product/Virtual/Admin/NonBank linkages and validations", () => {
  const context = {
    targets: [
      {
        channelCode: "100596",
        channelName: "测试银行",
        channelType: "MT01",
        channelStatus: "ST01",
        internal: false,
        participantCount: 1,
      },
    ],
    channels: [],
    branches: [
      {
        businessChannelCode: "100596",
        participantCode: "000023129",
        branchType: "2",
        branchClass: "202",
        corporateClass: "CC00",
        provinceCode: "31",
        fullNameZh: "测试总行",
        shortNameZh: "测试总行",
        branchStatus: "ST01",
        transactionAccountStatus: "ST01",
        custodyAccountStatus: "ST01",
        legalRepresentative: "张三",
        contactName: "李四",
        contactPhone: "021-88880000",
        fax: "021-88880001",
        postCode: "200120",
        address: "上海市浦东新区",
      },
    ],
  };

  const mem005 = subjectNotificationDialog("branchUnicast", context, BUSINESS_DATE);
  const brTpField = fieldByName(mem005, "branchType");
  const corpClassField = fieldByName(mem005, "corporateClass");
  const txIdField = fieldByName(mem005, "transactionAccountId");
  const regIdField = fieldByName(mem005, "custodyAccountId");
  const prodBegField = fieldByName(mem005, "productBeginDate");
  const brStsField = fieldByName(mem005, "branchStatus");

  // BrTp=5 虚拟资管：自动 CC00，清空并禁用 TxAcctId/RegAcctId/TxAcctSts/RegAcctSts 与产品有效期
  const toVirtual = brTpField.onChange("5", { branchStatus: "ST01" });
  assert.equal(toVirtual.corporateClass, "CC00");
  assert.equal(toVirtual.transactionAccountId, "");
  assert.equal(toVirtual.custodyAccountId, "");
  assert.equal(toVirtual.transactionAccountStatus, "");
  assert.equal(toVirtual.custodyAccountStatus, "");
  assert.equal(txIdField.disabled({ branchType: "5" }), true);
  assert.equal(regIdField.disabled({ branchType: "5" }), true);
  assert.equal(prodBegField.disabled({ branchType: "2", corporateClass: "CC00" }), true);

  // BrTp=4 非法人产品：自动 CC02，启用产品有效期
  const toProduct = brTpField.onChange("4", { branchStatus: "ST01" });
  assert.equal(toProduct.corporateClass, "CC02");
  assert.deepEqual(
    corpClassField.options({ branchType: "4" }).map((o) => o.value),
    ["CC02"],
  );
  assert.equal(prodBegField.disabled({ branchType: "4", corporateClass: "CC02" }), false);

  // BrSts=ST03 联动注销交易/托管账户状态
  const toCancel = brStsField.onChange("ST03", { branchType: "2" });
  assert.equal(toCancel.transactionAccountStatus, "ST03");
  assert.equal(toCancel.custodyAccountStatus, "ST03");

  const base = defaultValuesOf(mem005);
  assert.equal(mem005.validate(base), null);
  assert.match(mem005.validate({ ...base, changeType: "AT01" }), /已存在/);
  assert.match(mem005.validate({ ...base, participantCode: "999999999", changeType: "AT02" }), /不存在/);
  assert.match(mem005.validate({ ...base, branchAccountName: "一".repeat(31) }), /30 字/);
  assert.match(mem005.validate({ ...base, nonBankAcctSvcr: "100000000001" }), /同时填写/);
  assert.match(
    mem005.validate({
      ...base,
      admin1Id: "ADM01",
      admin1Name: "甲",
      admin1Status: "US01",
      admin2Id: "ADM01",
      admin2Name: "乙",
      admin2Status: "US01",
    }),
    /不能相同/,
  );
  assert.match(
    mem005.validate({ ...base, branchStatus: "ST03", transactionAccountStatus: "ST01" }),
    /不能仍为有效/,
  );
  assert.match(
    mem005.validate({
      ...base,
      branchType: "4",
      branchClass: "401",
      corporateClass: "CC02",
      productBeginDate: "2026-12-10",
      productEndDate: "2026-12-01",
    }),
    /不能早于/,
  );
});

test("P0-6 & MEM.003: excludes canceled-branch traders, restricts UT04, links Cel/CelPubMk", () => {
  assert.deepEqual(
    TRADER_USER_TYPE_OPTIONS.map((o) => o.value),
    ["UT04"],
  );
  const context = {
    targets: [{ channelCode: "100596", channelName: "银行A", channelType: "MT01", channelStatus: "ST01" }],
    channels: [{ channelCode: "100596", channelType: "MT01", channelStatus: "ACTIVE" }],
    branches: [
      { businessChannelCode: "100596", participantCode: "000023128", branchStatus: "ST03", fullNameZh: "已注销支行" },
      { businessChannelCode: "100596", participantCode: "000023129", branchStatus: "ST01", fullNameZh: "正常总行" },
    ],
    traders: [
      { businessChannelCode: "100596", participantCode: "000023128", userId: "OLDTR", userName: "旧交易员", userStatus: "US01" },
      { businessChannelCode: "100596", participantCode: "000023129", userId: "NEWTR", userName: "新交易员", userStatus: "US01" },
    ],
  };
  const dialog = subjectNotificationDialog("trader", context, BUSINESS_DATE);
  const preset = fieldByName(dialog, "presetTrader");
  assert.equal(preset.defaultValue, "100596:000023129:NEWTR");
  assert.equal(preset.options.some((o) => o.value.includes("OLDTR")), false);

  const mobilePubField = fieldByName(dialog, "mobilePublicFlag");
  assert.equal(mobilePubField.disabled({ mobile: "" }), true);
  assert.equal(mobilePubField.disabled({ mobile: "13800138000" }), false);

  const persField = fieldByName(dialog, "personalized");
  assert.match(persField.label, /个性签名/);

  const base = defaultValuesOf(dialog);
  assert.equal(dialog.validate(base), null);
  assert.match(dialog.validate({ ...base, changeType: "AT01" }), /已存在/);
  assert.match(dialog.validate({ ...base, userId: "BAD_ID!" }), /1–10 位字母或数字/);
  assert.match(dialog.validate({ ...base, email: "中文@bank.com" }), /不含中文/);
});

test("MEM.004: presetRelation for CC01/CC02, disables broadcast on CC02/future, detects cycles", () => {
  const context = {
    targets: [{ channelCode: "100596", channelName: "银行A", channelType: "MT01", channelStatus: "ST01" }],
    branches: [
      { businessChannelCode: "100596", participantCode: "000023129", branchStatus: "ST01", fullNameZh: "机构1" },
      { businessChannelCode: "100596", participantCode: "000023130", branchStatus: "ST01", fullNameZh: "机构2" },
      { businessChannelCode: "100596", participantCode: "000023131", branchStatus: "ST03", fullNameZh: "机构3" },
    ],
    relations: [
      {
        original_participant_code: "000023131",
        current_participant_code: "000023129",
        relation_status: "ACTIVE",
        effective_date: "2026-12-03",
      },
      {
        original_participant_code: "000023129",
        current_participant_code: "000023130",
        relation_status: "ACTIVE",
        effective_date: "2026-12-10",
      },
    ],
  };
  const dialog = subjectNotificationDialog("relation", context, BUSINESS_DATE);
  const chgField = fieldByName(dialog, "changeType");
  const alsoField = fieldByName(dialog, "alsoBroadcastMem002");

  // CC02 自动禁用联动广播 MEM002 且回填第一条有效承接关系
  const toCc02 = chgField.onChange("CC02", {});
  assert.equal(toCc02.alsoBroadcastMem002, "false");
  assert.equal(toCc02.originalParticipantCode, "000023131");
  assert.equal(toCc02.currentParticipantCode, "000023129");
  assert.equal(alsoField.disabled({ changeType: "CC02", effectiveDate: BUSINESS_DATE }), true);
  assert.equal(alsoField.disabled({ changeType: "CC00", effectiveDate: "2026-12-10" }), true);

  // 环路校验：000023129 -> 000023130 已存在，新增 000023130 -> 000023129 必须拦截
  assert.match(
    dialog.validate({
      changeType: "CC00",
      originalParticipantCode: "000023130",
      currentParticipantCode: "000023129",
      effectiveDate: BUSINESS_DATE,
    }),
    /循环引用/,
  );

  // CC01 操作不存在的承接关系必须拦截
  assert.match(
    dialog.validate({
      changeType: "CC01",
      originalParticipantCode: "000023130",
      currentParticipantCode: "000023131",
      effectiveDate: BUSINESS_DATE,
    }),
    /不存在或已撤销/,
  );

  const payload = subjectNotificationPayload("relation", {
    presetRelation: "000023131->000023129",
    changeType: "CC02",
    originalParticipantCode: "000023131",
    currentParticipantCode: "000023129",
    alsoBroadcastMem002: "false",
  });
  assert.equal(payload.presetRelation, undefined);
  assert.equal(payload.alsoBroadcastMem002, false);
});

test("MEM.006: enforces SS00 stage and strict up-XSD FxCd & Email regexes", () => {
  const branch = { businessChannelCode: "100596", participantCode: "000023129" };
  assert.match(
    validateMem006Form({ selectedBranch: branch, fields: { contactName: "张三" }, systemStatus: "SS01" }),
    /日终阶段/,
  );
  assert.match(
    validateMem006Form({ selectedBranch: branch, fields: { fax: "021-10000001" } }),
    /固话格式/,
  );
  assert.equal(
    validateMem006Form({ selectedBranch: branch, fields: { fax: "021-88880001" } }),
    "",
  );
  assert.match(
    validateMem006Form({ selectedBranch: branch, fields: { email: "ops@bank.com.cn" } }),
    /域名仅单点/,
  );
  assert.match(
    validateMem006Form({ selectedBranch: branch, fields: { email: "a.b@bank.com" } }),
    /用户名不含点/,
  );
  assert.equal(
    validateMem006Form({ selectedBranch: branch, fields: { email: "ops_1@bank.com" } }),
    "",
  );
  assert.match(
    validateMem006Form({ selectedBranch: branch, fields: { leiCode: "SHORT" } }),
    /20 位/,
  );
});

test("P0-3/4/5 & MEM.007: preset mapping, AcctFctvDt/AcctDueDt, OT03 delete, supply-chain & financial rules", () => {
  const ent = {
    id: 10,
    businessChannelCode: "100596",
    socCode: "91310000MA1K3A001X",
    customerName: "示例企业",
    businessAddress: "上海市陆家嘴环路1号",
    technologyFlag: "1",
    customerStatus: "ACTIVE",
  };
  const accts = [
    {
      enterpriseId: 10,
      businessChannelCode: "100596",
      accountName: "基本户",
      accountNo: "6222000000000001",
      openBankId: "100596000001",
      accountType: "AT01",
      effectiveFrom: "2026-01-01",
      effectiveTo: "2030-12-31",
      backupClearingFlag: "1",
      accountStatus: "ACTIVE",
    },
  ];

  // P0-4: businessAddress / technologyFlag 正确回填，不再静默清空
  const preset = extractPresetEnterpriseState(ent, accts, "100596", false, "OT02");
  assert.equal(preset.corp.mainBusinessAddress, "上海市陆家嘴环路1号");
  assert.equal(preset.prop.techFlag, "1");
  assert.equal(preset.accounts[0].acctFctvDt, "2026-01-01");
  assert.equal(preset.accounts[0].acctDueDt, "2030-12-31");

  // P0-5: 半填第 2 条结算账户必须拦截
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      isSupplyChain: false,
      allowedBankCodes: ["100596000001"],
      changeCategory: "CC00",
      applyDate: BUSINESS_DATE,
      corp: { socCode: "91310000MA1K999999", customerName: "新企业" },
      accounts: [
        { acctName: "户1", acctNo: "62220001", acctSvcr: "100596000001", acctType: "AT01" },
        { acctName: "", acctNo: "", acctSvcr: "100596000001", acctType: "AT01" },
      ],
    }),
    /结算账户 #2：请填写账户名称/,
  );

  // 金融机构同法人开户行校验
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      isSupplyChain: false,
      allowedBankCodes: ["100596000001"],
      changeCategory: "CC00",
      applyDate: BUSINESS_DATE,
      corp: { socCode: "91310000MA1K999999", customerName: "新企业" },
      accounts: [
        { acctName: "户1", acctNo: "62220001", acctSvcr: "999999999999", acctType: "AT01" },
      ],
    }),
    /同法人/,
  );

  // AcctDueDt < AcctFctvDt 必须拦截
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      isSupplyChain: false,
      allowedBankCodes: ["100596000001"],
      changeCategory: "CC00",
      applyDate: BUSINESS_DATE,
      corp: { socCode: "91310000MA1K999999", customerName: "新企业" },
      accounts: [
        {
          acctName: "户1",
          acctNo: "62220001",
          acctSvcr: "100596000001",
          acctType: "AT01",
          acctFctvDt: "2026-12-10",
          acctDueDt: "2026-12-01",
        },
      ],
    }),
    /不能早于账户生效日/,
  );

  // 供应链平台 CC00 新增必须恰好 1 个备用清算账户
  assert.match(
    validateMem007Form({
      channelCode: "880501",
      isSupplyChain: true,
      changeCategory: "CC00",
      applyDate: BUSINESS_DATE,
      corp: { socCode: "91310000MA1K999999", customerName: "供应链企业" },
      accounts: [
        { acctName: "户1", acctNo: "62220001", acctSvcr: "100000000001", acctType: "AT01", autoClsFlag: "1" },
        { acctName: "户2", acctNo: "62220002", acctSvcr: "100000000001", acctType: "AT02", autoClsFlag: "1" },
      ],
    }),
    /有且仅有 1 个备用清算路径账户/,
  );

  // CC01 + SC02/SC03/SC05 + OT02 空提交必须拦截
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      changeCategory: "CC01",
      subChangeCategory: "SC02",
      subOperType: "OT02",
      applyDate: BUSINESS_DATE,
      corp: { socCode: ent.socCode },
      prop: {},
    }),
    /至少选择一项属性信息/,
  );
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      changeCategory: "CC01",
      subChangeCategory: "SC03",
      subOperType: "OT02",
      applyDate: BUSINESS_DATE,
      corp: { socCode: ent.socCode },
      rating: { creditRating: "AAA", ratingSubject: "", ratingDueDate: "" },
    }),
    /须同时填写/,
  );
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      changeCategory: "CC01",
      subChangeCategory: "SC05",
      subOperType: "OT02",
      applyDate: BUSINESS_DATE,
      corp: { socCode: ent.socCode },
      legalRep: { legalRepName: "张三", legalRepDocType: "DC01", legalRepDocNo: "" },
    }),
    /必须同时填写或同时留空/,
  );

  // CC02 注销存在有效结算账户前置拦截
  assert.match(
    validateMem007Form({
      channelCode: "100596",
      changeCategory: "CC02",
      applyDate: BUSINESS_DATE,
      corp: { socCode: ent.socCode },
      channelEnterprises: [ent],
      channelActiveAccountsByEnterpriseId: new Map([[10, accts]]),
    }),
    /仍有 1 个有效结算账户/,
  );

  // CC01 + SC04 + OT02 + AcctOperTp=OT03 允许 AcctType 留空，且载荷剥离无关字段
  assert.equal(
    validateMem007Form({
      channelCode: "100596",
      isSupplyChain: false,
      allowedBankCodes: ["100596000001"],
      changeCategory: "CC01",
      subChangeCategory: "SC04",
      subOperType: "OT02",
      acctOperTp: "OT03",
      applyDate: BUSINESS_DATE,
      corp: { socCode: ent.socCode },
      accounts: [{ acctName: "基本户", acctNo: "6222000000000001", acctSvcr: "100596000001", acctType: "" }],
    }),
    "",
  );
  const delPayload = buildMem007Payload({
    channelCode: "100596",
    isSupplyChain: false,
    applyDate: BUSINESS_DATE,
    changeCategory: "CC01",
    subChangeCategory: "SC04",
    subOperType: "OT02",
    acctOperTp: "OT03",
    corp: { socCode: ent.socCode, customerName: "示例企业" },
    accounts: [
      {
        acctName: "基本户",
        acctNo: "6222000000000001",
        acctSvcr: "100596000001",
        acctType: "",
        acctFctvDt: "2026-01-01",
        agentName: "经办人",
      },
    ],
  });
  assert.equal(delPayload.customerName, undefined);
  assert.equal(delPayload.accounts[0].acctType, undefined);
  assert.equal(delPayload.accounts[0].acctFctvDt, undefined);
  assert.equal(delPayload.accounts[0].agentName, undefined);
});
