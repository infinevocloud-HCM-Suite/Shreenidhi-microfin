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

@description('Shared Azure Container Registry login server (leave empty to use crinfinevo)')
param acrLoginServer string = ''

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

@description('Provision MySQL read replica mysql-sn-prod-replica (deferred until T-26 Reports launches)')
param deployReplica bool = false

@description('Primary MySQL SKU (Standard_D2ads_v5 in prod; Standard_B2s optional pre-go-live)')
param mysqlPrimarySku string = 'Standard_D2ads_v5'

@description('Primary MySQL SKU tier (GeneralPurpose or Burstable)')
@allowed([
  'GeneralPurpose'
  'Burstable'
])
param mysqlPrimaryTier string = 'GeneralPurpose'

@description('Keep MySQL publicNetworkAccess Enabled during initial user/schema bootstrap only')
param mysqlPublicAccess bool = true

@description('Enable MySQL Entra ID admin (requires Directory Readers on id-sn-mysql-dir-prod, never id-sn-app-prod)')
param enableEntraAdmin bool = false

@description('Attach Private Endpoint pe-kv-sn-prod (fallback if Container Apps secretRef fails under Service Endpoint)')
param deployKvPrivateEndpoint bool = false

@description('Enable Front Door origin lockdown (ipSecurityRestrictions, FRONT_DOOR_ID, remove origin custom domains)')
param joinFrontDoor bool = false

@description('Shared Front Door profile GUID for X-Azure-FDID verification')
param frontDoorId string = ''

@description('AzureFrontDoor.Backend CIDR prefixes resolved by scripts/afd-prefixes.sh')
param frontDoorBackendPrefixes array = []

@description('Shared Log Analytics workspace resource id for subscription Activity Log alerts (law-infinevo-shared)')
param sharedLogAnalyticsId string = ''

var tags = {
  app: 'shreenidhi-microfin'
  env: env
  owner: 'shreenidhi'
  ticket: 'T-28'
}

var isAll = deployOnly == 'all'
var effectiveAcrLoginServer = empty(acrLoginServer) ? 'crinfinevo${environment().suffixes.acrLoginServer}' : acrLoginServer
var corsOrigins = joinFrontDoor ? 'https://localhost' : (empty(webHost) ? '' : 'https://${webHost}')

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

module keyvault 'modules/keyvault.bicep' = {
  name: 'deploy-keyvault-${env}'
  params: {
    location: location
    env: env
    caeSubnetId: isAll ? vnet!.outputs.caeSubnetId : ''
    peSubnetId: isAll ? vnet!.outputs.peSubnetId : ''
    kvDnsZoneId: isAll ? privateDns!.outputs.kvZoneId : ''
    deployKvPrivateEndpoint: deployKvPrivateEndpoint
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
    tags: tags
  }
}

module staticweb 'modules/staticweb.bicep' = if (isAll) {
  name: 'deploy-staticweb-${env}'
  params: {
    location: swaLocation
    env: env
    webHost: webHost
    joinFrontDoor: joinFrontDoor
    tags: tags
  }
}

module mysql 'modules/mysql.bicep' = if (isAll) {
  name: 'deploy-mysql-${env}'
  params: {
    location: location
    env: env
    adminGroupObjectId: adminGroupObjectId
    mysqlDirIdentityId: isAll ? identity!.outputs.mysqlDirIdentityId : ''
    enableEntraAdmin: enableEntraAdmin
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
    acrLoginServer: effectiveAcrLoginServer
    keyVaultUri: keyvault.outputs.keyVaultUri
    appIdentityId: isAll ? identity!.outputs.appIdentityId : ''
    apiImage: apiImage
    bootstrap: bootstrap
    apiHost: apiHost
    dbHost: isAll ? mysql!.outputs.primaryFqdn : ''
    reportDbHost: isAll ? (deployReplica ? mysql!.outputs.replicaFqdn : mysql!.outputs.primaryFqdn) : ''
    corsAllowedOrigins: corsOrigins
    caeSubnetId: isAll ? vnet!.outputs.caeSubnetId : ''
    joinFrontDoor: joinFrontDoor
    frontDoorId: frontDoorId
    frontDoorBackendPrefixes: frontDoorBackendPrefixes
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
    sharedLogAnalyticsId: sharedLogAnalyticsId
    containerAppId: isAll ? containerapps!.outputs.containerAppId : ''
    mysqlPrimaryId: isAll ? mysql!.outputs.primaryId : ''
    deployReplica: deployReplica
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
    storageName: isAll ? storage!.outputs.storageName : ''
    containerAppName: isAll ? containerapps!.outputs.containerAppName : ''
    mysqlPrimaryName: isAll ? mysql!.outputs.primaryName : ''
    deployReplica: deployReplica
    mysqlReplicaName: isAll ? mysql!.outputs.replicaName : ''
    staticWebName: isAll ? staticweb!.outputs.staticWebName : ''
  }
}

output vnetName string = isAll ? vnet!.outputs.vnetName : ''
output keyVaultName string = keyvault.outputs.keyVaultName
output mysqlPrimaryFqdn string = isAll ? mysql!.outputs.primaryFqdn : ''
output mysqlReplicaFqdn string = isAll ? mysql!.outputs.replicaFqdn : ''
output apiDefaultFqdn string = isAll ? containerapps!.outputs.fqdn : ''
output swaDefaultHostname string = isAll ? staticweb!.outputs.defaultHostname : ''
output acrLoginServer string = effectiveAcrLoginServer
output appInsightsName string = isAll ? monitoring!.outputs.appInsightsName : ''
