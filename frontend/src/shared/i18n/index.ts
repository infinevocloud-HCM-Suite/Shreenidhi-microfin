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
import centresEn from './en/centres.json';
import loansEn from './en/loans.json';
import collectionEn from './en/collection.json';
import centreCollectionEn from './en/centreCollection.json';
import reportsEn from './en/reports.json';
import sharedEn from './en/shared.json';
import appEn from './en/app.json';
import dashboardEn from './en/dashboard.json';
import commonKn from './kn/common.json';
import shellKn from './kn/shell.json';
import errorsKn from './kn/errors.json';
import validationKn from './kn/validation.json';
import authKn from './kn/auth.json';
import accountKn from './kn/account.json';
import settingsKn from './kn/settings.json';
import rolesKn from './kn/roles.json';
import usersKn from './kn/users.json';
import quoteKn from './kn/quote.json';
import locationsKn from './kn/locations.json';
import ledgerKn from './kn/ledger.json';
import agentAllocationKn from './kn/agentAllocation.json';
import handoverKn from './kn/handover.json';
import customersKn from './kn/customers.json';
import pipelineKn from './kn/pipeline.json';
import membersKn from './kn/members.json';
import centresKn from './kn/centres.json';
import loansKn from './kn/loans.json';
import collectionKn from './kn/collection.json';
import centreCollectionKn from './kn/centreCollection.json';
import reportsKn from './kn/reports.json';
import sharedKn from './kn/shared.json';
import appKn from './kn/app.json';
import dashboardKn from './kn/dashboard.json';

export const LANG_STORAGE_KEY = 'sn.lang';
export const SUPPORTED_LANGUAGES = ['en', 'kn'] as const;
export type SupportedLanguage = (typeof SUPPORTED_LANGUAGES)[number];

export function isSupportedLanguage(value: unknown): value is SupportedLanguage {
  return value === 'en' || value === 'kn';
}

export function readStoredLanguage(
  storage: Pick<Storage, 'getItem'> | undefined =
    typeof localStorage !== 'undefined' ? localStorage : undefined,
): SupportedLanguage {
  if (!storage) return 'en';
  const stored = storage.getItem(LANG_STORAGE_KEY);
  return isSupportedLanguage(stored) ? stored : 'en';
}

function readInitialLanguage(): SupportedLanguage {
  if (typeof localStorage !== 'undefined') {
    const rawSession = localStorage.getItem('sn.session');
    if (rawSession) {
      try {
        const parsed = JSON.parse(rawSession) as { user?: { preferredLanguage?: unknown } };
        if (isSupportedLanguage(parsed?.user?.preferredLanguage)) {
          return parsed.user.preferredLanguage;
        }
      } catch {
        // Ignore malformed session; fall back to sn.lang
      }
    }
  }
  return readStoredLanguage();
}

export function applyDocumentLanguage(lang: SupportedLanguage): void {
  if (typeof document !== 'undefined') {
    document.documentElement.lang = lang;
  }
  if (typeof localStorage !== 'undefined') {
    localStorage.setItem(LANG_STORAGE_KEY, lang);
  }
}

const NAMESPACES = [
  'common',
  'shell',
  'errors',
  'validation',
  'auth',
  'account',
  'settings',
  'roles',
  'users',
  'quote',
  'locations',
  'ledger',
  'agentAllocation',
  'handover',
  'customers',
  'pipeline',
  'members',
  'centres',
  'loans',
  'collection',
  'centreCollection',
  'reports',
  'shared',
  'app',
  'dashboard',
] as const;

export async function initI18n(): Promise<typeof i18n> {
  const initialLang = readInitialLanguage();
  applyDocumentLanguage(initialLang);

  await i18n.use(initReactI18next).init({
    lng: initialLang,
    fallbackLng: 'en',
    defaultNS: 'common',
    ns: [...NAMESPACES],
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
        centres: centresEn,
        loans: loansEn,
        collection: collectionEn,
        centreCollection: centreCollectionEn,
        reports: reportsEn,
        shared: sharedEn,
        app: appEn,
        dashboard: dashboardEn,
      },
      kn: {
        common: commonKn,
        shell: shellKn,
        errors: errorsKn,
        validation: validationKn,
        auth: authKn,
        account: accountKn,
        settings: settingsKn,
        roles: rolesKn,
        users: usersKn,
        quote: quoteKn,
        locations: locationsKn,
        ledger: ledgerKn,
        agentAllocation: agentAllocationKn,
        handover: handoverKn,
        customers: customersKn,
        pipeline: pipelineKn,
        members: membersKn,
        centres: centresKn,
        loans: loansKn,
        collection: collectionKn,
        centreCollection: centreCollectionKn,
        reports: reportsKn,
        shared: sharedKn,
        app: appKn,
        dashboard: dashboardKn,
      },
    },
    interpolation: {
      escapeValue: false,
    },
  });

  i18n.on('languageChanged', (lng) => {
    const valid: SupportedLanguage = isSupportedLanguage(lng) ? lng : 'en';
    applyDocumentLanguage(valid);
  });

  return i18n;
}

export default i18n;
