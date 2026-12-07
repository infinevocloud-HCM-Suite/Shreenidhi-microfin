export type LoanType = 'BUSINESS' | 'GROUP';

export interface SessionUser {
  id: number;
  username: string;
  displayName: string;
  workspaces: LoanType[];
  branchIds: number[];
}

export interface Session {
  accessToken: string;
  user: SessionUser;
  workspace: LoanType | null;
  actions: string[];
}

export interface ApiFieldError {
  field: string;
  code: string;
  message: string;
}

export interface ApiError {
  status: number;
  code: string;
  title: string;
  detail: string;
  errors?: ApiFieldError[];
  requestId?: string;
}
