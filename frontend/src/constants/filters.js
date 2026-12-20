export const EMPTY_DOWNLINK_FILTERS = {
  sendStatus: "",
  taskType: "",
  messageCode: "",
  messageId: "",
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  targetParticipantCode: "",
  businessDate: "",
  errorKeyword: "",
};

export const EMPTY_CANCELLATION_FILTERS = {
  businessDate: "",
  cancelType: "",
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  status: "",
  messageId: "",
  reasonKeyword: "",
};

export const EMPTY_TRADE_INFO_FILTERS = {
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  billBehavior: "",
  registrationType: "",
  status: "",
  tradeMode: "",
  company: "",
  documentNo: "",
  dateFrom: "",
  dateTo: "",
};

export const EMPTY_DAY_END_FILTERS = {
  jobCode: "",
  runStatus: "",
  keyword: "",
  attention: false,
};

export const EMPTY_FILE_FILTERS = {
  businessDate: "",
  fileType: "",
  jobStatus: "",
};

export const EMPTY_RECON_FILTERS = {
  businessDate: "",
  reconStatus: "",
};

export const EMPTY_DISCOUNT_FILTERS = {
  dateFrom: "",
  dateTo: "",
  businessCategory: "",
  businessStatus: "",
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  applicantParticipantCode: "",
  investorParticipantCode: "",
  clearingOrderNo: "",
};

export const EMPTY_MESSAGE_FILTERS = {
  messageCode: "",
  originalMessageCode: "",
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  billType: "",
  messageId: "",
  originalMessageId: "",
  channelCode: "",
  direction: "",
  processingStatus: "",
  sendStatus: "",
  deliveryEndpoint: "",
  routeMatchType: "",
  timeFrom: "",
  timeTo: "",
  fuzzyMatch: "",
};

export const EMPTY_FAILURE_FILTERS = {
  messageCode: "",
  originalMessageCode: "",
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  messageId: "",
  originalMessageId: "",
  errorKeyword: "",
  channelCode: "",
  timeFrom: "",
  timeTo: "",
  failureStage: "",
  resolutionStatus: "",
};

export const EMPTY_BILL_FILTERS = {
  packageNo: "",
  subrangeStart: "",
  subrangeEnd: "",
  billType: "",
  billStatus: "",
  circulationFlag: "",
  restriction: "",
  dueDateFrom: "",
  dueDateTo: "",
  drawerName: "",
  acceptorName: "",
  currentHolderName: "",
  fuzzyMatch: "",
};

export const EMPTY_SUBJECT_FILTERS = {
  channelCode: "",
  customerName: "",
  socCode: "",
  subjectIdentifier: "",
  ticketAccountNo: "",
  customerStatus: "",
};

export const EMPTY_SETTLEMENT_ACCOUNT_FILTERS = {
  channelCode: "",
  accountNo: "",
  accountName: "",
};

export const EMPTY_TICKET_ACCOUNT_FILTERS = {
  channelCode: "",
  accountNo: "",
  enterpriseName: "",
};

export const EMPTY_EVENT_FILTERS = {
  channelCode: "",
  entityType: "",
  entityKey: "",
  messageCode: "",
  eventType: "",
};
