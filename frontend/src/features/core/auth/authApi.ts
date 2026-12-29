import { apiClient, callRefreshEndpoint } from '../../../shared/api/client';
import type { LoanType, ProfileView, Session, SupportedLanguage } from '../../../shared/api/types';

export const authApi = {
  async login(username: string, password: string): Promise<Session> {
    const response = await apiClient.post<Session>('/auth/login', {
      username: username.trim(),
      password,
    });
    return response.data;
  },

  async pickWorkspace(choice: LoanType): Promise<Session> {
    const response = await apiClient.post<Session>('/auth/workspace', { choice });
    return response.data;
  },

  async setDefaultWorkspace(choice: LoanType | null): Promise<ProfileView> {
    const response = await apiClient.put<ProfileView>('/auth/default-workspace', { choice });
    return response.data;
  },

  async setLanguage(language: SupportedLanguage): Promise<ProfileView> {
    const response = await apiClient.put<ProfileView>('/auth/language', { language });
    return response.data;
  },

  async changePassword(currentPassword: string, newPassword: string): Promise<Session> {
    const response = await apiClient.post<Session>('/auth/password', {
      currentPassword,
      newPassword,
    });
    return response.data;
  },

  async me(): Promise<ProfileView> {
    const response = await apiClient.get<ProfileView>('/auth/me');
    return response.data;
  },

  async logout(): Promise<void> {
    await apiClient.post('/auth/logout');
  },

  refresh(refreshToken: string): Promise<Session> {
    return callRefreshEndpoint(refreshToken);
  },

  async forgotPassword(email: string): Promise<{ accepted: boolean }> {
    const response = await apiClient.post<{ accepted: boolean }>('/auth/forgot-password', {
      email: email.trim(),
    });
    return response.data;
  },

  async resetPassword(token: string, newPassword: string): Promise<void> {
    await apiClient.post('/auth/reset-password', {
      token: token.trim(),
      newPassword,
    });
  },
};
