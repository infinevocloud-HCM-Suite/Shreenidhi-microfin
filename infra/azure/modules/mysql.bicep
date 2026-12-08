@description('Azure region for MySQL servers')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Object id of the HCM admins Entra group')
param adminGroupObjectId string

@description('User-assigned managed identity resource id attached for Entra admin')
param appIdentityId string

@description('Log Analytics workspace resource id for diagnostics')
param logAnalyticsId string

@description('Enable zone-redundant high availability')
param mysqlHa bool = false

@secure()
@description('Administrator password for snadmin from Key Vault')
param mysqlAdminPassword string

@description('Standard tags applied to every resource')
param tags object

var primaryName = 'mysql-sn-${env}'
var replicaName = 'mysql-sn-${env}-replica'

var serverParams = [
  { name: 'lower_case_table_names', value: '1' }
  { name: 'character_set_server', value: 'utf8mb4' }
  { name: 'collation_server', value: 'utf8mb4_0900_ai_ci' }
  { name: 'time_zone', value: '+05:30' }
  { name: 'require_secure_transport', value: 'ON' }
  { name: 'tls_version', value: 'TLSv1.2,TLSv1.3' }
  { name: 'sql_generate_invisible_primary_key', value: 'OFF' }
  { name: 'audit_log_enabled', value: 'ON' }
  { name: 'audit_log_events', value: 'CONNECTION' }
  { name: 'slow_query_log', value: 'ON' }
  { name: 'long_query_time', value: '2' }
]

var databases = [
  'sn_core'
  'sn_business'
  'sn_group'
]

resource primaryServer 'Microsoft.DBforMySQL/flexibleServers@2023-12-30' = {
  name: primaryName
  location: location
  tags: tags
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${appIdentityId}': {}
    }
  }
  sku: {
    name: 'Standard_D2ads_v5'
    tier: 'GeneralPurpose'
  }
  properties: {
    administratorLogin: 'snadmin'
    administratorLoginPassword: mysqlAdminPassword
    version: '8.4'
    storage: {
      storageSizeGB: 64
      autoGrow: 'Enabled'
      autoIoScaling: 'Enabled'
    }
    backup: {
      backupRetentionDays: 35
      geoRedundantBackup: 'Enabled'
    }
    highAvailability: {
      mode: mysqlHa ? 'ZoneRedundant' : 'Disabled'
    }
    maintenanceWindow: {
      customWindow: 'Enabled'
      dayOfWeek: 6
      startHour: 21
      startMinute: 30
    }
    network: {
      publicNetworkAccess: 'Enabled'
    }
  }
}

resource entraAdmin 'Microsoft.DBforMySQL/flexibleServers/administrators@2023-12-30' = {
  parent: primaryServer
  name: 'ActiveDirectory'
  properties: {
    administratorType: 'ActiveDirectory'
    login: 'hcm-admins'
    sid: adminGroupObjectId
    tenantId: subscription().tenantId
    identityResourceId: appIdentityId
  }
}

resource primaryConfigs 'Microsoft.DBforMySQL/flexibleServers/configurations@2023-12-30' = [
  for p in serverParams: {
    parent: primaryServer
    name: p.name
    properties: {
      value: p.value
      source: 'user-override'
    }
  }
]

resource primaryAllowAzure 'Microsoft.DBforMySQL/flexibleServers/firewallRules@2023-12-30' = {
  parent: primaryServer
  name: 'AllowAllWindowsAzureIps'
  properties: {
    startIpAddress: '0.0.0.0'
    endIpAddress: '0.0.0.0'
  }
}

resource primaryDatabases 'Microsoft.DBforMySQL/flexibleServers/databases@2023-12-30' = [
  for db in databases: {
    parent: primaryServer
    name: db
    properties: {
      charset: 'utf8mb4'
      collation: 'utf8mb4_0900_ai_ci'
    }
  }
]

resource primaryDiagnostics 'Microsoft.Insights/diagnosticSettings@2021-05-01-preview' = {
  name: 'diag-${primaryName}'
  scope: primaryServer
  properties: {
    workspaceId: logAnalyticsId
    logs: [
      {
        category: 'MySqlAuditLogs'
        enabled: true
      }
      {
        category: 'MySqlSlowLogs'
        enabled: true
      }
    ]
  }
}

resource replicaServer 'Microsoft.DBforMySQL/flexibleServers@2023-12-30' = {
  name: replicaName
  location: location
  tags: tags
  sku: {
    name: 'Standard_D2ads_v5'
    tier: 'GeneralPurpose'
  }
  properties: {
    createMode: 'Replica'
    sourceServerResourceId: primaryServer.id
    network: {
      publicNetworkAccess: 'Enabled'
    }
  }
  dependsOn: [
    primaryConfigs
    entraAdmin
  ]
}

resource replicaAllowAzure 'Microsoft.DBforMySQL/flexibleServers/firewallRules@2023-12-30' = {
  parent: replicaServer
  name: 'AllowAllWindowsAzureIps'
  properties: {
    startIpAddress: '0.0.0.0'
    endIpAddress: '0.0.0.0'
  }
}

resource replicaDiagnostics 'Microsoft.Insights/diagnosticSettings@2021-05-01-preview' = {
  name: 'diag-${replicaName}'
  scope: replicaServer
  properties: {
    workspaceId: logAnalyticsId
    logs: [
      {
        category: 'MySqlAuditLogs'
        enabled: true
      }
      {
        category: 'MySqlSlowLogs'
        enabled: true
      }
    ]
  }
}

output primaryId string = primaryServer.id
output primaryName string = primaryServer.name
output primaryFqdn string = primaryServer.properties.fullyQualifiedDomainName
output replicaId string = replicaServer.id
output replicaName string = replicaServer.name
output replicaFqdn string = replicaServer.properties.fullyQualifiedDomainName
