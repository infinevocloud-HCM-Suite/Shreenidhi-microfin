@description('Azure region for storage account')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Container Apps subnet resource id for free Storage Service Endpoint ACL')
param caeSubnetId string

@description('Private Endpoints subnet resource id (also carries the Storage Service Endpoint, as built)')
param peSubnetId string

@description('Standard tags applied to every resource')
param tags object

resource storageAccount 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: 'stsndocs${env}'
  location: location
  tags: tags
  kind: 'StorageV2'
  sku: {
    name: 'Standard_GRS'
  }
  properties: {
    allowBlobPublicAccess: false
    allowSharedKeyAccess: false
    minimumTlsVersion: 'TLS1_2'
    supportsHttpsTrafficOnly: true
    accessTier: 'Hot'
    publicNetworkAccess: 'Enabled'
    networkAcls: {
      bypass: 'AzureServices'
      defaultAction: 'Deny'
      virtualNetworkRules: [
        {
          id: caeSubnetId
          action: 'Allow'
        }
        {
          id: peSubnetId
          action: 'Allow'
        }
      ]
    }
  }
}

resource blobServices 'Microsoft.Storage/storageAccounts/blobServices@2023-05-01' = {
  parent: storageAccount
  name: 'default'
  properties: {
    isVersioningEnabled: true
    deleteRetentionPolicy: {
      enabled: true
      days: 30
    }
    containerDeleteRetentionPolicy: {
      enabled: true
      days: 30
    }
  }
}

resource loanDocsContainer 'Microsoft.Storage/storageAccounts/blobServices/containers@2023-05-01' = {
  parent: blobServices
  name: 'loan-docs'
  properties: {
    publicAccess: 'None'
  }
}

output storageId string = storageAccount.id
output storageName string = storageAccount.name
