targetScope = 'resourceGroup'

@description('Environment name (prod by default; parameterised so T-31a can create a temporary trial copy)')
param env string = 'prod'

@description('Primary Azure region')
param location string = 'centralindia'

@description('Static Web App region (eastasia because India is unavailable)')
param swaLocation string = 'eastasia'

@description('Custom web hostname (set before DNS/TLS step)')
param webHost string = ''

@description('Custom API hostname (set before DNS/TLS step)')
param apiHost string = ''

@description('Monthly resource group budget amount (no default; set at deploy time)')
param monthlyBudget int

@description('Comma-separated alert email addresses')
param alertEmails string

@description('Object id of the HCM Suite admins Entra group')
param adminGroupObjectId string

@description('API container image reference')
param apiImage string = 'mcr.microsoft.com/k8se/quickstart:latest'

@description('Bootstrap mode disables probes before first real API image')
param bootstrap bool = true

@description('Deploy Key Vault first so secrets can be seeded before MySQL reads mysql-admin-password')
@allowed([
  'keyvault'
  'all'
])
param deployOnly string = 'all'

@description('Enable MySQL zone-redundant high availability')
param mysqlHa bool = false

var tags = {
  app: 'shreenidhi-microfin'
  env: env
  owner: 'shreenidhi'
  ticket: 'T-28'
}

var isAll = deployOnly == 'all'
var corsOrigins = empty(webHost) ? '' : 'https://${webHost}'

module keyvault 'modules/keyvault.bicep' = {
  name: 'deploy-keyvault-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

resource existingKv 'Microsoft.KeyVault/vaults@2023-07-01' existing = {
  name: keyvault.outputs.keyVaultName
}

module monitoring 'modules/monitoring.bicep' = if (isAll) {
  name: 'deploy-monitoring-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

module registry 'modules/registry.bicep' = if (isAll) {
  name: 'deploy-registry-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

module identity 'modules/identity.bicep' = if (isAll) {
  name: 'deploy-identity-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

module storage 'modules/storage.bicep' = if (isAll) {
  name: 'deploy-storage-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

module staticweb 'modules/staticweb.bicep' = if (isAll) {
  name: 'deploy-staticweb-${env}'
  params: {
    location: swaLocation
    env: env
    webHost: webHost
    tags: tags
  }
}

module mysql 'modules/mysql.bicep' = if (isAll) {
  name: 'deploy-mysql-${env}'
  params: {
    location: location
    env: env
    adminGroupObjectId: adminGroupObjectId
    appIdentityId: isAll ? identity!.outputs.appIdentityId : ''
    logAnalyticsId: isAll ? monitoring!.outputs.logAnalyticsId : ''
    mysqlHa: mysqlHa
    mysqlAdminPassword: existingKv.getSecret('mysql-admin-password')
    tags: tags
  }
}

module containerapps 'modules/containerapps.bicep' = if (isAll) {
  name: 'deploy-containerapps-${env}'
  params: {
    location: location
    env: env
    logAnalyticsName: isAll ? monitoring!.outputs.logAnalyticsName : ''
    appInsightsConnectionString: isAll ? monitoring!.outputs.appInsightsConnectionString : ''
    acrLoginServer: isAll ? registry!.outputs.loginServer : ''
    keyVaultUri: keyvault.outputs.keyVaultUri
    appIdentityId: isAll ? identity!.outputs.appIdentityId : ''
    apiImage: apiImage
    bootstrap: bootstrap
    apiHost: apiHost
    dbHost: isAll ? mysql!.outputs.primaryFqdn : ''
    reportDbHost: isAll ? mysql!.outputs.replicaFqdn : ''
    corsAllowedOrigins: corsOrigins
    tags: tags
  }
}

module alerts 'modules/alerts.bicep' = if (isAll) {
  name: 'deploy-alerts-${env}'
  params: {
    location: location
    env: env
    alertEmails: alertEmails
    appInsightsId: isAll ? monitoring!.outputs.appInsightsId : ''
    logAnalyticsId: isAll ? monitoring!.outputs.logAnalyticsId : ''
    containerAppId: isAll ? containerapps!.outputs.containerAppId : ''
    mysqlPrimaryId: isAll ? mysql!.outputs.primaryId : ''
    mysqlReplicaId: isAll ? mysql!.outputs.replicaId : ''
    apiHost: apiHost
    webHost: webHost
    tags: tags
  }
}

module budget 'modules/budget.bicep' = if (isAll) {
  name: 'deploy-budget-${env}'
  params: {
    env: env
    monthlyBudget: monthlyBudget
    alertEmails: alertEmails
  }
}

module rbac 'modules/rbac.bicep' = {
  name: 'deploy-rbac-${env}'
  params: {
    env: env
    keyVaultOnly: !isAll
    adminGroupObjectId: adminGroupObjectId
    keyVaultName: keyvault.outputs.keyVaultName
    appIdentityPrincipalId: isAll ? identity!.outputs.appIdentityPrincipalId : ''
    githubIdentityPrincipalId: isAll ? identity!.outputs.githubIdentityPrincipalId : ''
    registryName: isAll ? registry!.outputs.registryName : ''
    storageName: isAll ? storage!.outputs.storageName : ''
    containerAppName: isAll ? containerapps!.outputs.containerAppName : ''
    mysqlPrimaryName: isAll ? mysql!.outputs.primaryName : ''
    mysqlReplicaName: isAll ? mysql!.outputs.replicaName : ''
    staticWebName: isAll ? staticweb!.outputs.staticWebName : ''
  }
}

output keyVaultName string = keyvault.outputs.keyVaultName
output mysqlPrimaryFqdn string = isAll ? mysql!.outputs.primaryFqdn : ''
output mysqlReplicaFqdn string = isAll ? mysql!.outputs.replicaFqdn : ''
output apiDefaultFqdn string = isAll ? containerapps!.outputs.fqdn : ''
output swaDefaultHostname string = isAll ? staticweb!.outputs.defaultHostname : ''
output acrLoginServer string = isAll ? registry!.outputs.loginServer : ''
output appInsightsName string = isAll ? monitoring!.outputs.appInsightsName : ''
