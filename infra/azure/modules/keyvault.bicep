@description('Azure region for Key Vault')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Key Vault name (kv-sn-prodd in prod: kv-sn-prod is globally taken)')
param keyVaultName string

@description('Container Apps subnet resource id for Service Endpoint ACL (empty during deployOnly=keyvault bootstrap)')
param caeSubnetId string = ''

@description('Private Endpoints subnet resource id (used only when deployKvPrivateEndpoint is true)')
param peSubnetId string = ''

@description('Private DNS zone id for vaultcore (used only when deployKvPrivateEndpoint is true)')
param kvDnsZoneId string = ''

@description('Attach Private Endpoint pe-kv-sn-prod (fallback if Container Apps secretRef fails under Service Endpoint)')
param deployKvPrivateEndpoint bool = false

@description('Log Analytics workspace resource id for AuditEvent logs (empty during deployOnly=keyvault)')
param logAnalyticsId string = ''

@description('Standard tags applied to every resource')
param tags object

var lockVaultToSubnet = !empty(caeSubnetId)

resource keyVault 'Microsoft.KeyVault/vaults@2023-07-01' = {
  name: keyVaultName
  location: location
  tags: tags
  properties: {
    tenantId: subscription().tenantId
    sku: {
      family: 'A'
      name: 'standard'
    }
    enableRbacAuthorization: true
    enablePurgeProtection: true
    enableSoftDelete: true
    softDeleteRetentionInDays: 90
    enabledForTemplateDeployment: true
    publicNetworkAccess: 'Enabled'
    networkAcls: {
      bypass: 'AzureServices'
      defaultAction: lockVaultToSubnet ? 'Deny' : 'Allow'
      virtualNetworkRules: lockVaultToSubnet
        ? [
            {
              id: caeSubnetId
            }
          ]
        : []
    }
  }
}

resource kvPrivateEndpoint 'Microsoft.Network/privateEndpoints@2023-11-01' = if (deployKvPrivateEndpoint && !empty(peSubnetId) && !empty(kvDnsZoneId)) {
  name: 'pe-kv-sn-${env}'
  location: location
  tags: tags
  properties: {
    subnet: {
      id: peSubnetId
    }
    privateLinkServiceConnections: [
      {
        name: 'pe-kv-sn-${env}-connection'
        properties: {
          privateLinkServiceId: keyVault.id
          groupIds: [
            'vault'
          ]
        }
      }
    ]
  }
}

resource kvDnsZoneGroup 'Microsoft.Network/privateEndpoints/privateDnsZoneGroups@2023-11-01' = if (deployKvPrivateEndpoint && !empty(peSubnetId) && !empty(kvDnsZoneId)) {
  parent: kvPrivateEndpoint
  name: 'default'
  properties: {
    privateDnsZoneConfigs: [
      {
        name: 'vault-config'
        properties: {
          privateDnsZoneId: kvDnsZoneId
        }
      }
    ]
  }
}

resource kvDiagnostics 'Microsoft.Insights/diagnosticSettings@2021-05-01-preview' = if (!empty(logAnalyticsId)) {
  name: 'diag-kv-sn-${env}'
  scope: keyVault
  properties: {
    workspaceId: logAnalyticsId
    logs: [
      {
        category: 'AuditEvent'
        enabled: true
      }
    ]
  }
}

output keyVaultId string = keyVault.id
output keyVaultName string = keyVault.name
output keyVaultUri string = keyVault.properties.vaultUri
