export type LoanType = 'BUSINESS' | 'GROUP';

export type SupportedLanguage = 'en' | 'kn';

export interface SessionUser {
  id: number;
  username: string;
  displayName: string;
  workspaces: LoanType[];
  branchIds: number[];
  defaultWorkspace?: LoanType | null;
  preferredLanguage?: SupportedLanguage;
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
  preferredLanguage: SupportedLanguage;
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
  properties?: Record<string, unknown>;
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}

export interface StateView {
  id: number;
  code: string;
  name: string;
  active: boolean;
  activeRegions: number;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface RegionView {
  id: number;
  code: string;
  name: string;
  stateId: number;
  stateName: string;
  stateActive: boolean;
  active: boolean;
  activeBranches: number;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface BranchView {
  id: number;
  code: string;
  name: string;
  branchType: RoleLoanType;
  regionId: number;
  regionName: string;
  stateId: number;
  stateName: string;
  regionActive: boolean;
  address: string | null;
  phone: string | null;
  receiptPrefix: string | null;
  active: boolean;
  activeUsers: number;
  openLoans: number | null;
  createdAt: string | null;
  updatedAt: string | null;
}

export interface LocationOption {
  id: number;
  code: string;
  name: string;
}

export interface LocationRegionOption extends LocationOption {
  stateId: number;
}

export interface LocationBranchOption extends LocationOption {
  regionId: number;
  branchType: RoleLoanType;
}

export interface LocationOptions {
  states: LocationOption[];
  regions: LocationRegionOption[];
  branches: LocationBranchOption[];
}
