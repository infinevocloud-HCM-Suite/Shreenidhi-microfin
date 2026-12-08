using './main.bicep'

param env = readEnvironmentVariable('SN_ENV', 'prod')
param location = readEnvironmentVariable('SN_LOCATION', 'centralindia')
param swaLocation = readEnvironmentVariable('SN_SWA_LOCATION', 'eastasia')
param webHost = readEnvironmentVariable('SN_WEB_HOST', '')
param apiHost = readEnvironmentVariable('SN_API_HOST', '')
param monthlyBudget = int(readEnvironmentVariable('SN_MONTHLY_BUDGET', '0'))
param alertEmails = readEnvironmentVariable('SN_ALERT_EMAILS', '')
param adminGroupObjectId = readEnvironmentVariable('SN_ADMIN_GROUP_OBJECT_ID', '')
param apiImage = readEnvironmentVariable('SN_API_IMAGE', 'mcr.microsoft.com/k8se/quickstart:latest')
param bootstrap = bool(readEnvironmentVariable('SN_BOOTSTRAP', 'true'))
param deployOnly = readEnvironmentVariable('SN_DEPLOY_ONLY', 'all')
param mysqlHa = bool(readEnvironmentVariable('SN_MYSQL_HA', 'false'))
