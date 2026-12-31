import type {
  ApplicationStatus,
  RepaymentFrequency,
  StageStatus,
} from '../../business/pipeline/types';

export type GroupDocStatus = 'PENDING' | 'OK' | 'REJECTED';
export type GroupDocAction = 'APPROVE' | 'SEND_BACK' | 'REJECT';
export type GroupTeleResult = 'VERIFIED' | 'NOT_VERIFIED' | 'UNREACHABLE' | 'REFUSED' | 'CALL_BACK';
export type GroupTeleAction = 'LOG_ATTEMPT' | 'COMPLETE' | 'SEND_BACK' | 'REJECT';

export interface GroupDocumentView {
  id: number | null;
  memberFileId: number;
  appliesTo: 'MEMBER' | 'NOMINEE';
  fileType: string;
  fileName: string;
  contentType: string;
  sizeBytes: number;
  active: boolean;
  verificationStatus: GroupDocStatus;
  verifiedBy: number | null;
  verifiedByName: string | null;
  verifiedAt: string | null;
  remarks: string | null;
  viewedByMe: boolean;
}

export interface GroupTeleAttemptView {
  id: number;
  person: 'MEMBER';
  phoneCalled: string | null;
  attemptNo: number;
  callDate: string;
  calledAt: string;
  calledBy: number;
  calledByName: string | null;
  result: GroupTeleResult;
  nextCallOn: string | null;
  remarks: string | null;
}

export interface GroupTeleVerificationView {
  phoneCalled: string | null;
  phoneMasked: string | null;
  failedAttempts: number;
  maxTeleAttempts: number;
  remainingAttempts: number;
  verified: boolean;
  attempts: GroupTeleAttemptView[];
}

export interface GroupApplicationListRow {
  id: number;
  applicationNumber: string;
  memberId: number;
  memberNumber: string | null;
  memberName: string | null;
  centreId: number;
  centreNumber: string | null;
  centreName: string | null;
  branchId: number;
  branchName: string | null;
  productId: number;
  productName: string | null;
  requestedAmount: number;
  sanctionedAmount: number | null;
  tenureMonths: number;
  repaymentFrequency: RepaymentFrequency;
  currentStage: string | null;
  stageStatus: StageStatus;
  status: ApplicationStatus;
  appliedOn: string;
}

export interface GroupApplicationDetail {
  id: number;
  applicationNumber: string;
  member: {
    id: number;
    memberNumber: string;
    name: string;
    phone: string | null;
    aadhaarNumber: string | null;
    panNumber: string | null;
    status: string;
    branchName: string | null;
  } | null;
  nomineeName: string | null;
  centreId: number;
  centreNumber: string | null;
  centreName: string | null;
  branchId: number;
  branchName: string | null;
  productId: number;
  productCode: string;
  productName: string;
  requestedAmount: number;
  sanctionedAmount: number | null;
  interestRate: number;
  rateBasis: 'MONTHLY' | 'ANNUAL';
  interestMethod: 'FLAT';
  repaymentFrequency: RepaymentFrequency;
  rateOverriddenBy: number | null;
  tenureMonths: number;
  loanPurpose: string | null;
  currentStage: string | null;
  stageStatus: StageStatus;
  status: ApplicationStatus;
  rejectionReason: string | null;
  appliedOn: string;
  version: number;
  createdAt: string;
  createdBy: number;
  documents: GroupDocumentView[];
  teleVerification: GroupTeleVerificationView;
}

export interface GroupApplicationCreateRequest {
  memberId: number;
  productId: number;
  requestedAmount: number;
  tenureMonths: number;
  repaymentFrequency: RepaymentFrequency;
  interestRate?: number | null;
  loanPurpose?: string | null;
}

export interface GroupApplicationUpdateRequest {
  productId: number;
  requestedAmount: number;
  tenureMonths: number;
  repaymentFrequency: RepaymentFrequency;
  interestRate?: number | null;
  loanPurpose?: string | null;
  version: number;
  remarks?: string | null;
}

export interface GroupDocumentCheckInput {
  memberFileId: number;
  status: GroupDocStatus;
  remarks?: string | null;
}

export interface GroupDocumentVerifyRequest {
  action: GroupDocAction;
  checks: GroupDocumentCheckInput[];
  remarks?: string | null;
}

export interface GroupTeleVerificationRequest {
  action: GroupTeleAction;
  attempt?: {
    result: GroupTeleResult;
    nextCallOn?: string | null;
    remarks?: string | null;
  } | null;
  toStage?: string | null;
  remarks?: string | null;
}
