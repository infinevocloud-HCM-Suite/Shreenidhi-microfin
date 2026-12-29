import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';
import commonEn from './en/common.json';
import shellEn from './en/shell.json';
import errorsEn from './en/errors.json';
import validationEn from './en/validation.json';
import authEn from './en/auth.json';
import accountEn from './en/account.json';
import settingsEn from './en/settings.json';
import rolesEn from './en/roles.json';
import usersEn from './en/users.json';
import quoteEn from './en/quote.json';
import locationsEn from './en/locations.json';
import ledgerEn from './en/ledger.json';
import agentAllocationEn from './en/agentAllocation.json';
import handoverEn from './en/handover.json';
import customersEn from './en/customers.json';
import pipelineEn from './en/pipeline.json';
import membersEn from './en/members.json';
import loansEn from './en/loans.json';
import collectionEn from './en/collection.json';
import reportsEn from './en/reports.json';
import sharedEn from './en/shared.json';
import appEn from './en/app.json';

export const LANG_STORAGE_KEY = 'sn.lang';
export const SUPPORTED_LANGUAGES = ['en'] as const;
export type SupportedLanguage = (typeof SUPPORTED_LANGUAGES)[number];

export function readStoredLanguage(): SupportedLanguage {
  if (typeof localStorage === 'undefined') return 'en';
  const stored = localStorage.getItem(LANG_STORAGE_KEY);
  return stored === 'en' ? 'en' : 'en';
}

export function applyDocumentLanguage(lang: SupportedLanguage): void {
  if (typeof document !== 'undefined') {
    document.documentElement.lang = lang;
  }
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(LANG_STORAGE_KEY, lang);
  }
}

export async function initI18n(): Promise<typeof i18n> {
  const initialLang = readStoredLanguage();
  applyDocumentLanguage(initialLang);

  await i18n.use(initReactI18next).init({
    lng: initialLang,
    fallbackLng: 'en',
    defaultNS: 'common',
    ns: ['common', 'shell', 'errors', 'validation', 'auth', 'account', 'settings', 'roles', 'users', 'quote', 'locations', 'ledger', 'agentAllocation', 'handover', 'customers', 'pipeline', 'members', 'loans', 'reports', 'shared', 'app'],
    resources: {
      en: {
        common: commonEn,
        shell: shellEn,
        errors: errorsEn,
        validation: validationEn,
        auth: authEn,
        account: accountEn,
        settings: settingsEn,
        roles: rolesEn,
        users: usersEn,
        quote: quoteEn,
        locations: locationsEn,
        ledger: ledgerEn,
        agentAllocation: agentAllocationEn,
        handover: handoverEn,
        customers: customersEn,
        pipeline: pipelineEn,
        members: membersEn,
        loans: loansEn,
        collection: collectionEn,
        reports: reportsEn,
        shared: sharedEn,
        app: appEn,
      },
    },
    interpolation: {
      escapeValue: false,
    },
  });

  i18n.on('languageChanged', (lng) => {
    const valid: SupportedLanguage = lng === 'en' ? 'en' : 'en';
    applyDocumentLanguage(valid);
  });

  return i18n;
}

export default i18n;
