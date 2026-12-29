export type ApplicationStatus = 'IN_PROGRESS' | 'APPROVED' | 'REJECTED' | 'DISBURSED';
export type StageStatus = 'PENDING' | 'SENT_BACK' | 'DONE' | 'FAILED';
export type RateBasis = 'MONTHLY' | 'ANNUAL';
export type InterestMethod = 'FLAT' | 'REDUCING';
export type RepaymentFrequency = 'DAILY' | 'WEEKLY' | 'FORTNIGHTLY' | 'MONTHLY';
export type DocumentAppliesTo = 'APPLICANT' | 'GUARANTOR' | 'SHOP' | 'DISBURSEMENT';
export type ApplicationFileSource = 'APPLICATION_FILE' | 'CUSTOMER_FILE';
export type DocVerificationResult = 'APPROVED' | 'CORRECTION' | 'REJECTED';
export type DocCheckResult = 'VERIFIED' | 'REJECTED';
export type TelePerson = 'APPLICANT' | 'GUARANTOR_1' | 'GUARANTOR_2';
export type TeleCallResult = 'VERIFIED' | 'NO_ANSWER' | 'WRONG_NUMBER' | 'REFUSED' | 'CALLBACK';
export type TeleAction = 'LOG_ATTEMPT' | 'COMPLETE' | 'SEND_BACK' | 'REJECT';
export type FeeAction = 'PAY' | 'WAIVE';
export type ProcessingFeeStatus = 'DUE' | 'PAID' | 'WAIVED';
export type ShopVerificationResult = 'APPROVED' | 'REJECTED';
export type ShopRejectCause =
  | 'SHOP_NOT_FOUND'
  | 'CLOSED_PERMANENTLY'
  | 'ADDRESS_MISMATCH'
  | 'BUSINESS_MISMATCH'
  | 'INSUFFICIENT_STOCK'
  | 'OTHER';

export interface StageInfo {
  code: string;
  name: string;
  sortOrder: number;
  sendBackBarrier: boolean;
  permissionCode: string;
}

export interface StageEventView {
  seq: number;
  kind: 'START' | 'COMPLETE' | 'SEND_BACK' | 'REJECT';
  fromStage: string | null;
  fromStatus: StageStatus | null;
  toStage: string;
  toStatus: StageStatus;
  applicationStatus: ApplicationStatus;
  at: string;
  byUserId: number;
  byUserName: string;
  remarks: string | null;
}

export interface StageView {
  applicationId: number;
  currentStage: string;
  stageStatus: StageStatus;
  status: ApplicationStatus;
}

export interface BusinessApplicationListRow {
  id: number;
  applicationNumber: string;
  customerId: number;
  customerName: string;
  branchId: number;
  branchName: string;
  productId: number;
  productName: string;
  requestedAmount: number;
  tenureMonths: number;
  currentStage: string;
  stageStatus: StageStatus;
  status: ApplicationStatus;
  appliedOn: string;
  createdBy: number;
  createdByName: string;
}

export interface GuarantorView {
  id: number;
  seqNo: number;
  customerId: number | null;
  name: string;
  phone: string;
  aadhaarNumber: string;
  panNumber: string | null;
  relation: string;
  relationLabel: string;
  relationOther: string | null;
  occupation: string | null;
  address: string | null;
}

export interface GuarantorInput {
  name: string;
  phone: string;
  aadhaarNumber: string;
  panNumber?: string;
  relation: string;
  relationOther?: string;
  occupation?: string;
  address?: string;
}

export interface ApplicationFileView {
  id: number;
  source: ApplicationFileSource;
  guarantorId: number | null;
  appliesTo: DocumentAppliesTo;
  fileType: string;
  fileTypeLabel: string;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  uploadedAt: string;
  uploadedByName: string;
  active: boolean;
  removedAt: string | null;
  removeReason: string | null;
}

export interface BusinessApplicationDetail {
  id: number;
  version: number;
  applicationNumber: string;
  customerId: number;
  customerName: string;
  customerPhone: string;
  customerAadhaar: string;
  branchId: number;
  branchName: string;
  productId: number;
  productCode: string;
  productName: string;
  requestedAmount: number;
  sanctionedAmount: number | null;
  interestRate: number;
  rateBasis: RateBasis;
  interestMethod: InterestMethod;
  repaymentFrequency: RepaymentFrequency;
  rateOverriddenBy: number | null;
  rateOverriddenByName: string | null;
  tenureMonths: number;
  loanPurpose: string | null;
  hasExistingLoan: boolean;
  existingLoanAmount: number | null;
  existingLoanProvider: string | null;
  existingLoanEndDate: string | null;
  shopAddress: string | null;
  yearsInBusiness: number | null;
  monthlyIncome: number | null;
  termsAccepted: boolean;
  currentStage: string;
  stageStatus: StageStatus;
  status: ApplicationStatus;
  rejectionReason: string | null;
  appliedOn: string;
  createdBy: number;
  createdByName: string;
  createdAt: string;
  guarantors: GuarantorView[];
  applicantFiles: ApplicationFileView[];
  files: ApplicationFileView[];
}

export interface BusinessApplicationCreateRequest {
  customerId: number;
  branchId: number;
  productId: number;
  requestedAmount: number;
  tenureMonths: number;
  repaymentFrequency?: RepaymentFrequency;
  interestRate?: number;
  rateBasis?: RateBasis;
  loanPurpose?: string;
  shopAddress?: string;
  hasExistingLoan?: boolean;
  existingLoanAmount?: number;
  existingLoanProvider?: string;
  existingLoanEndDate?: string;
  monthlyIncome?: number;
  yearsInBusiness?: number;
  termsAccepted?: boolean;
  guarantors: GuarantorInput[];
}

export interface BusinessApplicationUpdateRequest extends BusinessApplicationCreateRequest {
  version: number;
}

export interface ChecklistFileView {
  fileSource: ApplicationFileSource;
  fileId: number;
  fileType: string;
  fileName: string;
  contentType: string;
  uploadedAt: string;
}

export interface ChecklistItemView {
  documentType: string;
  appliesTo: DocumentAppliesTo;
  mandatory: boolean;
  guarantorId: number | null;
  guarantorSeqNo: number | null;
  guarantorName: string | null;
  satisfied: boolean;
  files: ChecklistFileView[];
}

export interface DocumentCheckView {
  fileSource: ApplicationFileSource;
  fileId: number;
  result: DocCheckResult;
  remarks: string | null;
}

export interface DocumentRoundView {
  id: number;
  roundNo: number;
  result: DocVerificationResult;
  remarks: string | null;
  verifiedByName: string;
  verifiedAt: string;
  checks: DocumentCheckView[];
}

export interface TeleAttemptView {
  id: number;
  person: TelePerson;
  attemptNo: number;
  phoneCalled: string;
  result: TeleCallResult;
  nextCallOn: string | null;
  remarks: string | null;
  calledByName: string;
  callDate: string;
}

export interface TeleSubjectView {
  person: TelePerson;
  guarantorId: number | null;
  name: string;
  currentPhone: string;
  status: string;
  failedCount: number;
  attemptsLeft: number;
}

export interface VerificationSummary {
  applicationId: number;
  currentStage: string;
  stageStatus: StageStatus;
  version: number;
  maxTeleAttempts: number;
  checklist: ChecklistItemView[];
  documentRounds: DocumentRoundView[];
  teleAttempts: TeleAttemptView[];
  teleSubjects: TeleSubjectView[];
}

export interface DocumentCheckInput {
  fileSource: ApplicationFileSource;
  fileId: number;
  result: DocCheckResult;
  remarks?: string;
}

export interface DocumentVerifyRequest {
  expectedStage: string;
  version: number;
  result: DocVerificationResult;
  remarks?: string;
  checks: DocumentCheckInput[];
}

export interface TeleAttemptInput {
  person: TelePerson;
  result: TeleCallResult;
  nextCallOn?: string;
  remarks?: string;
}

export interface TeleVerificationRequest {
  expectedStage: string;
  version: number;
  action: TeleAction;
  remarks?: string;
  toStage?: string;
  attempts: TeleAttemptInput[];
}

export interface FeeView {
  applicationId: number;
  version: number;
  sanctionedAmount: number;
  defaultFeePercent: number;
  feePercent: number;
  feePercentOverriddenBy: number | null;
  feeAmount: number;
  gstPercent: number;
  gstAmount: number;
  totalDue: number;
  backdateLimitDays: number;
  status: ProcessingFeeStatus;
  amountPaid: number | null;
  paidOn: string | null;
  paymentMode: string | null;
  paymentReference: string | null;
  collectedBy: number | null;
  remarks: string | null;
  chargeId: number | null;
  receiptId: number | null;
}

export interface FeeActionRequest {
  version: number;
  action: FeeAction;
  /** Decimal strings: the backend parses them into BigDecimal; no client-side arithmetic. */
  feePercent?: string;
  amountPaid?: string;
  paidOn?: string;
  paymentMode?: string;
  paymentReference?: string;
  remarks?: string;
}

export interface ShopVerificationRoundView {
  id: number;
  roundNo: number;
  visitDate: string;
  visitedBy: number;
  visitedByName: string;
  visitedAt: string;
  addressVerified: boolean;
  activityVerified: boolean;
  existenceVerified: boolean;
  result: ShopVerificationResult;
  rejectCause: ShopRejectCause | null;
  remarks: string;
  latitude: number | null;
  longitude: number | null;
}

export interface ShopVerificationView {
  applicationId: number;
  version: number;
  rounds: ShopVerificationRoundView[];
  shopFiles: ApplicationFileView[];
}

export interface ShopVerificationRequest {
  version: number;
  visitDate?: string;
  addressVerified: boolean;
  activityVerified: boolean;
  existenceVerified: boolean;
  result: ShopVerificationResult;
  rejectCause?: ShopRejectCause;
  remarks: string;
}

export interface DisbursementView {
  applicationId: number;
  version: number;
  sanctionedAmount: number;
  backdateLimitDays: number;
  suggestedAgentUserId: number | null;
  disbursed: boolean;
  loanId: number | null;
  loanNumber: string | null;
  disbursedAmount: number | null;
  disbursedOn: string | null;
  mode: string | null;
  reference: string | null;
  remarks: string | null;
  proofFileId: number | null;
  collectionAgentUserId: number | null;
  disbursedBy: number | null;
}

export interface DisbursementRequest {
  version: number;
  disbursedAmount: number;
  disbursedOn: string;
  mode: string;
  reference?: string;
  remarks?: string;
  proofFileId?: number;
  collectionAgentUserId: number;
}

export interface DisbursementResponse {
  applicationId: number;
  loanId: number;
  loanNumber: string;
  disbursedAmount: number;
  disbursedOn: string;
  mode: string;
  collectionAgentUserId: number;
  currentStage: string;
  stageStatus: string;
  status: string;
}
