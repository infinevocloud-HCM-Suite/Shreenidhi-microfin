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

@description('Minimum accepted Android app versionCode; admins pass the live value from live-image.sh (T-30 rule 27)')
param appMinVersionCode string = '0'

@description('Android signing secrets are seeded in Key Vault (enables per-secret roles, T-30 rule 28)')
param androidSecretsSeeded bool = false

@description('Deploy Key Vault first so secrets can be seeded before MySQL reads mysql-admin-password')
@allowed([
  'keyvault'
  'all'
])
param deployOnly string = 'all'

@description('Enable MySQL zone-redundant high availability')
param mysqlHa bool = false

@description('Provision MySQL read replica mysql-sn-prod-replica (deferred until T-26 Reports launches)')
param deployReplica bool = false

@description('Primary MySQL SKU (Standard_B2s until go-live, as live; Standard_D2ads_v5 from T-31a)')
param mysqlPrimarySku string = 'Standard_B2s'

@description('Primary MySQL SKU tier (GeneralPurpose or Burstable)')
@allowed([
  'GeneralPurpose'
  'Burstable'
])
param mysqlPrimaryTier string = 'Burstable'

@description('Keep MySQL publicNetworkAccess Enabled during initial user/schema bootstrap only')
param mysqlPublicAccess bool = true

@description('Attach Private Endpoint pe-kv-sn-prod (fallback if Container Apps secretRef fails under Service Endpoint)')
param deployKvPrivateEndpoint bool = false

@description('Key Vault name (kv-sn-prodd: kv-sn-prod is globally taken)')
param keyVaultName string = 'kv-sn-prodd'

@description('API container vCPU (0.5 until go-live, 1.0 from T-31a)')
param apiCpu string = '0.5'

@description('API container memory (1Gi until go-live, 2Gi from T-31a)')
param apiMemory string = '1Gi'

var tags = {
  app: 'shreenidhi-microfin'
  env: env
  owner: 'shreenidhi'
  ticket: 'T-28'
}

var isAll = deployOnly == 'all'

module vnet 'modules/vnet.bicep' = if (isAll) {
  name: 'deploy-vnet-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

module privateDns 'modules/private-dns.bicep' = if (isAll) {
  name: 'deploy-privatedns-${env}'
  params: {
    vnetId: isAll ? vnet!.outputs.vnetId : ''
    vnetName: isAll ? vnet!.outputs.vnetName : 'vnet-sn-${env}'
    deployKvDnsZone: deployKvPrivateEndpoint
    tags: tags
  }
}

module monitoring 'modules/monitoring.bicep' = if (isAll) {
  name: 'deploy-monitoring-${env}'
  params: {
    location: location
    env: env
    tags: tags
  }
}

module keyvault 'modules/keyvault.bicep' = {
  name: 'deploy-keyvault-${env}'
  params: {
    location: location
    env: env
    caeSubnetId: isAll ? vnet!.outputs.caeSubnetId : ''
    peSubnetId: isAll ? vnet!.outputs.peSubnetId : ''
    kvDnsZoneId: isAll ? privateDns!.outputs.kvZoneId : ''
    keyVaultName: keyVaultName
    deployKvPrivateEndpoint: deployKvPrivateEndpoint
    logAnalyticsId: isAll ? monitoring!.outputs.logAnalyticsId : ''
    tags: tags
  }
}

resource existingKv 'Microsoft.KeyVault/vaults@2023-07-01' existing = {
  name: keyvault.outputs.keyVaultName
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
    caeSubnetId: isAll ? vnet!.outputs.caeSubnetId : ''
    peSubnetId: isAll ? vnet!.outputs.peSubnetId : ''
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
    peSubnetId: isAll ? vnet!.outputs.peSubnetId : ''
    mysqlDnsZoneId: isAll ? privateDns!.outputs.mysqlZoneId : ''
    mysqlPrimarySku: mysqlPrimarySku
    mysqlPrimaryTier: mysqlPrimaryTier
    deployReplica: deployReplica
    mysqlPublicAccess: mysqlPublicAccess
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
    appIdentityClientId: isAll ? identity!.outputs.appIdentityClientId : ''
    storageName: isAll ? storage!.outputs.storageName : ''
    apiImage: apiImage
    bootstrap: bootstrap
    apiCpu: apiCpu
    apiMemory: apiMemory
    apiHost: apiHost
    dbHost: isAll ? mysql!.outputs.primaryFqdn : ''
    reportDbHost: isAll ? (deployReplica ? mysql!.outputs.replicaFqdn : mysql!.outputs.primaryFqdn) : ''
    corsAllowedOrigins: isAll ? 'https://${empty(webHost) ? staticweb!.outputs.defaultHostname : webHost},https://localhost' : ''
    appMinVersionCode: appMinVersionCode
    appDownloadUrl: isAll ? 'https://${empty(webHost) ? staticweb!.outputs.defaultHostname : webHost}/downloads/shreenidhi-finance.apk' : ''
    caeSubnetId: isAll ? vnet!.outputs.caeSubnetId : ''
    tags: tags
  }
}

// T-30 rule 26: Flyway migration job, pinned and started by the deploy pipeline.
module flywayJob 'modules/flyway-job.bicep' = if (isAll) {
  name: 'deploy-flyway-job-${env}'
  params: {
    location: location
    env: env
    containerAppEnvId: isAll ? containerapps!.outputs.environmentId : ''
    acrLoginServer: isAll ? registry!.outputs.loginServer : ''
    keyVaultUri: keyvault.outputs.keyVaultUri
    appIdentityId: isAll ? identity!.outputs.appIdentityId : ''
    apiImage: apiImage
    dbHost: isAll ? mysql!.outputs.primaryFqdn : ''
    appInsightsConnectionString: isAll ? monitoring!.outputs.appInsightsConnectionString : ''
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
    containerAppId: isAll ? containerapps!.outputs.containerAppId : ''
    mysqlPrimaryId: isAll ? mysql!.outputs.primaryId : ''
    deployReplica: deployReplica
    mysqlReplicaId: isAll ? mysql!.outputs.replicaId : ''
    apiHost: isAll ? (empty(apiHost) ? containerapps!.outputs.fqdn : apiHost) : ''
    webHost: isAll ? (empty(webHost) ? staticweb!.outputs.defaultHostname : webHost) : ''
    tags: tags
  }
}

module budget 'modules/budget.bicep' = if (isAll) {
  name: 'deploy-budget-${env}'
  params: {
    env: env
    monthlyBudget: monthlyBudget
    actionGroupId: isAll ? alerts!.outputs.actionGroupId : ''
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
    vnetName: isAll ? vnet!.outputs.vnetName : ''
    storageName: isAll ? storage!.outputs.storageName : ''
    containerAppName: isAll ? containerapps!.outputs.containerAppName : ''
    mysqlPrimaryName: isAll ? mysql!.outputs.primaryName : ''
    lockMysql: !mysqlPublicAccess
    deployReplica: deployReplica
    mysqlReplicaName: isAll ? mysql!.outputs.replicaName : ''
    staticWebName: isAll ? staticweb!.outputs.staticWebName : ''
    flywayJobName: isAll ? flywayJob!.outputs.jobName : ''
    androidSecretsSeeded: androidSecretsSeeded
  }
}

output vnetName string = isAll ? vnet!.outputs.vnetName : ''
output keyVaultName string = keyvault.outputs.keyVaultName
output mysqlPrimaryFqdn string = isAll ? mysql!.outputs.primaryFqdn : ''
output mysqlReplicaFqdn string = isAll ? mysql!.outputs.replicaFqdn : ''
output apiDefaultFqdn string = isAll ? containerapps!.outputs.fqdn : ''
output swaDefaultHostname string = isAll ? staticweb!.outputs.defaultHostname : ''
output acrLoginServer string = isAll ? registry!.outputs.loginServer : ''
output appInsightsName string = isAll ? monitoring!.outputs.appInsightsName : ''
