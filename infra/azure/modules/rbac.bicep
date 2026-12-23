@description('Environment name (e.g. prod)')
param env string

@description('Deploy only Key Vault role and lock (step 2 of first build)')
param keyVaultOnly bool = false

@description('Object id of the HCM admins Entra group')
param adminGroupObjectId string

@description('Key Vault name')
param keyVaultName string

@description('App managed identity principal id')
param appIdentityPrincipalId string = ''

@description('GitHub managed identity principal id')
param githubIdentityPrincipalId string = ''

@description('Container Registry name')
param registryName string = ''

@description('Virtual network name')
param vnetName string = ''

@description('Storage account name')
param storageName string = ''

@description('Container App name')
param containerAppName string = ''

@description('Primary MySQL server name')
param mysqlPrimaryName string = ''

@description('Attach lock-mysql-sn-prod only after bootstrap: the lock blocks firewall-rule deletes')
param lockMysql bool = false

@description('Whether mysql-sn-prod-replica is deployed')
param deployReplica bool = false

@description('Replica MySQL server name')
param mysqlReplicaName string = ''

@description('Static Web App name')
param staticWebName string = ''

@description('Flyway Container Apps job name (T-30 rule 28); empty skips the role')
param flywayJobName string = ''

@description('Android signing secrets exist in Key Vault (seed-android-keystore.sh ran): enables the per-secret roles (T-30 rule 28)')
param androidSecretsSeeded bool = false

// Built-in Azure role definition GUIDs (only place GUID literals appear in infra/azure)
var roleAcrPull = '7f951dda-4ed3-4680-a7ca-43fe172d538d'
var roleAcrPush = '8311e382-0749-4cb8-b61a-304f252e45ec'
var roleKvSecretsUser = '4633458b-17de-408a-b874-0445c86b69e6'
var roleKvSecretsOfficer = 'b86a8fe4-44ce-4948-aee5-eccb2c155cd7'
var roleStorageBlobContributor = 'ba92f5b4-2d11-453d-a403-e96b0029c9fe'
var roleContainerAppsContributor = '358470bc-b998-42bd-ab17-a7e34c199c0f'
var roleContributor = 'b24988ac-6180-42a0-ab88-20f7382dd24c'

resource kv 'Microsoft.KeyVault/vaults@2023-07-01' existing = {
  name: keyVaultName
}

resource acr 'Microsoft.ContainerRegistry/registries@2023-07-01' existing = if (!keyVaultOnly) {
  name: !keyVaultOnly ? registryName : 'acrsn${env}'
}

resource vnet 'Microsoft.Network/virtualNetworks@2023-11-01' existing = if (!keyVaultOnly) {
  name: !keyVaultOnly ? vnetName : 'vnet-sn-${env}'
}

resource mysqlDnsZone 'Microsoft.Network/privateDnsZones@2020-06-01' existing = if (!keyVaultOnly) {
  name: 'privatelink.mysql.database.azure.com'
}

resource storage 'Microsoft.Storage/storageAccounts@2023-05-01' existing = if (!keyVaultOnly) {
  name: !keyVaultOnly ? storageName : 'stsndocs${env}'
}

resource containerApp 'Microsoft.App/containerApps@2024-03-01' existing = if (!keyVaultOnly) {
  name: !keyVaultOnly ? containerAppName : 'ca-sn-api-${env}'
}

resource mysqlPrimary 'Microsoft.DBforMySQL/flexibleServers@2023-12-30' existing = if (!keyVaultOnly) {
  name: !keyVaultOnly ? mysqlPrimaryName : 'mysql-sn-${env}'
}

resource mysqlReplica 'Microsoft.DBforMySQL/flexibleServers@2023-12-30' existing = if (!keyVaultOnly && deployReplica) {
  name: !keyVaultOnly && deployReplica ? mysqlReplicaName : 'mysql-sn-${env}-replica'
}

resource swa 'Microsoft.Web/staticSites@2023-12-01' existing = if (!keyVaultOnly) {
  name: !keyVaultOnly ? staticWebName : 'swa-sn-web-${env}'
}

resource adminKvOfficer 'Microsoft.Authorization/roleAssignments@2022-04-01' = {
  scope: kv
  name: guid(kv.id, adminGroupObjectId, roleKvSecretsOfficer)
  properties: {
    principalId: adminGroupObjectId
    principalType: 'Group'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleKvSecretsOfficer)
  }
}

resource kvDeleteLock 'Microsoft.Authorization/locks@2020-05-01' = {
  scope: kv
  name: 'lock-kv-sn-${env}'
  properties: {
    level: 'CanNotDelete'
    notes: 'Prevent accidental deletion of production Key Vault'
  }
}

resource appAcrPull 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: acr
  name: guid(acr.id, appIdentityPrincipalId, roleAcrPull)
  properties: {
    principalId: appIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleAcrPull)
  }
}

resource appKvUser 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: kv
  name: guid(kv.id, appIdentityPrincipalId, roleKvSecretsUser)
  properties: {
    principalId: appIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleKvSecretsUser)
  }
}

resource appStorageBlob 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: storage
  name: guid(storage.id, appIdentityPrincipalId, roleStorageBlobContributor)
  properties: {
    principalId: appIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleStorageBlobContributor)
  }
}

resource githubAcrPush 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: acr
  name: guid(acr.id, githubIdentityPrincipalId, roleAcrPush)
  properties: {
    principalId: githubIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleAcrPush)
  }
}

resource githubAcrContributor 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: acr
  name: guid(acr.id, githubIdentityPrincipalId, roleContributor)
  properties: {
    principalId: githubIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleContributor) // az acr build needs scheduleRun
  }
}

resource githubAppContributor 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: containerApp
  name: guid(containerApp.id, githubIdentityPrincipalId, roleContainerAppsContributor)
  properties: {
    principalId: githubIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleContainerAppsContributor)
  }
}

resource githubMysqlContributor 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: mysqlPrimary
  name: guid(mysqlPrimary.id, githubIdentityPrincipalId, roleContributor)
  properties: {
    principalId: githubIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleContributor)
  }
}

resource githubSwaContributor 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly) {
  scope: swa
  name: guid(swa.id, githubIdentityPrincipalId, roleContributor)
  properties: {
    principalId: githubIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleContributor)
  }
}

// T-30 rule 28: the deploy pipeline pins and starts the Flyway job.
resource flywayJob 'Microsoft.App/jobs@2024-03-01' existing = if (!keyVaultOnly && !empty(flywayJobName)) {
  name: !empty(flywayJobName) ? flywayJobName : 'caj-flyway-${env}'
}

resource githubFlywayJobContributor 'Microsoft.Authorization/roleAssignments@2022-04-01' = if (!keyVaultOnly && !empty(flywayJobName)) {
  scope: flywayJob
  name: guid(flywayJob.id, githubIdentityPrincipalId, roleContributor)
  properties: {
    principalId: githubIdentityPrincipalId
    principalType: 'ServicePrincipal'
    roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleContributor)
  }
}

// T-30 rule 28: Android signing secrets, per-secret scope only. The secrets must exist first
// (seed-android-keystore.sh), so these are gated by androidSecretsSeeded (README order).
var androidSecretNames = ['android-keystore', 'android-keystore-password', 'android-key-password']

resource androidSecrets 'Microsoft.KeyVault/vaults/secrets@2023-07-01' existing = [
  for name in androidSecretNames: {
    parent: kv
    name: name
  }
]

resource githubAndroidSecretsUser 'Microsoft.Authorization/roleAssignments@2022-04-01' = [
  for (name, i) in androidSecretNames: if (!keyVaultOnly && androidSecretsSeeded) {
    scope: androidSecrets[i]
    name: guid(kv.id, name, githubIdentityPrincipalId, roleKvSecretsUser)
    properties: {
      principalId: githubIdentityPrincipalId
      principalType: 'ServicePrincipal'
      roleDefinitionId: subscriptionResourceId('Microsoft.Authorization/roleDefinitions', roleKvSecretsUser)
    }
  }
]

resource mysqlPrimaryLock 'Microsoft.Authorization/locks@2020-05-01' = if (!keyVaultOnly && lockMysql) {
  scope: mysqlPrimary
  name: 'lock-mysql-sn-${env}'
  properties: {
    level: 'CanNotDelete'
    notes: 'Prevent accidental deletion of production MySQL primary'
  }
}

resource mysqlReplicaLock 'Microsoft.Authorization/locks@2020-05-01' = if (!keyVaultOnly && deployReplica) {
  scope: mysqlReplica
  name: 'lock-mysql-sn-${env}-replica'
  properties: {
    level: 'CanNotDelete'
    notes: 'Prevent accidental deletion of production MySQL replica'
  }
}

resource storageLock 'Microsoft.Authorization/locks@2020-05-01' = if (!keyVaultOnly) {
  scope: storage
  name: 'lock-stsndocs${env}'
  properties: {
    level: 'CanNotDelete'
    notes: 'Prevent accidental deletion of production storage account'
  }
}

resource vnetDeleteLock 'Microsoft.Authorization/locks@2020-05-01' = if (!keyVaultOnly) {
  scope: vnet
  name: 'lock-${vnetName}'
  properties: {
    level: 'CanNotDelete'
    notes: 'Prevent accidental deletion of production virtual network'
  }
}

resource mysqlDnsDeleteLock 'Microsoft.Authorization/locks@2020-05-01' = if (!keyVaultOnly) {
  scope: mysqlDnsZone
  name: 'lock-dns-mysql-${env}'
  properties: {
    level: 'CanNotDelete'
    notes: 'Prevent accidental deletion of MySQL Private DNS zone'
  }
}
