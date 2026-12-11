export type LoanType = 'BUSINESS' | 'GROUP';

export interface SessionUser {
  id: number;
  username: string;
  displayName: string;
  workspaces: LoanType[];
  branchIds: number[];
  defaultWorkspace?: LoanType | null;
  workspaceRoles?: Partial<Record<LoanType, string[]>>;
}

export type RoleLoanType = 'BUSINESS' | 'GROUP' | 'BOTH';

export type MenuItemKind = 'GROUP' | 'ITEM';

export interface MenuNode {
  key: string;
  kind: MenuItemKind;
  labelKey: string;
  label: string;
  path: string | null;
  icon: string;
  children: MenuNode[];
}

export interface MenuLeaf {
  key: string;
  labelKey: string;
  label: string;
  path: string;
  icon: string;
}

export interface MenuView {
  workspace: LoanType | null;
  items: MenuNode[];
  phoneBar: MenuLeaf[];
  landingPath: string | null;
}

export interface Session {
  accessToken: string;
  expiresAt?: string;
  refreshToken?: string | null;
  refreshExpiresAt?: string | null;
  idleMinutes?: number;
  user: SessionUser;
  workspace: LoanType | null;
  actions: string[];
  mustResetPassword?: boolean;
}

export interface RoleRef {
  code: string;
  name: string;
  loanType: RoleLoanType;
}

export interface BranchRef {
  id: number;
  code: string;
  name: string;
}

export interface ProfileView {
  id: number;
  username: string;
  firstName: string;
  lastName: string | null;
  displayName: string;
  email: string | null;
  phoneMasked: string | null;
  employeeCode: string | null;
  designation: string | null;
  workspaces: LoanType[];
  workspace: LoanType | null;
  defaultWorkspace: LoanType | null;
  roles: RoleRef[];
  branches: BranchRef[];
  lastLoginAt: string | null;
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
