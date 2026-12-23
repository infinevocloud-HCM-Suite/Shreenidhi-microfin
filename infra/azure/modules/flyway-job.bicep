@description('Azure region for the job')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Container Apps managed environment resource id (cae-sn-<env>)')
param containerAppEnvId string

@description('Container Registry login server')
param acrLoginServer string

@description('Key Vault URI holding runtime secrets (ends with trailing slash)')
param keyVaultUri string

@description('User-assigned managed identity resource id (id-sn-app-<env>: AcrPull and Key Vault references, as T-28)')
param appIdentityId string

@description('Container image reference; the pipeline pins it to the release tag before each start (T-30 rule 10.2)')
param apiImage string

@description('Primary MySQL FQDN')
param dbHost string

@description('Application Insights connection string')
param appInsightsConnectionString string

@description('Standard tags applied to every resource')
param tags object

var kvBase = '${keyVaultUri}secrets'
var isAcrImage = startsWith(apiImage, '${acrLoginServer}/')

// T-30 rule 26: Flyway runs only in this manual job (SPRING_PROFILES_ACTIVE=prod,migrate) as
// sn_migrate, before any new revision; the app itself never migrates in production (rule 19).
resource flywayJob 'Microsoft.App/jobs@2024-03-01' = {
  name: 'caj-flyway-${env}'
  location: location
  tags: tags
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${appIdentityId}': {}
    }
  }
  properties: {
    environmentId: containerAppEnvId
    workloadProfileName: 'Consumption'
    configuration: {
      triggerType: 'Manual'
      manualTriggerConfig: {
        parallelism: 1
        replicaCompletionCount: 1
      }
      replicaTimeout: 1200
      replicaRetryLimit: 0
      registries: isAcrImage
        ? [
            {
              server: acrLoginServer
              identity: appIdentityId
            }
          ]
        : []
      secrets: [
        {
          name: 'db-migrate-password'
          keyVaultUrl: '${kvBase}/db-migrate-password'
          identity: appIdentityId
        }
      ]
    }
    template: {
      containers: [
        {
          name: 'caj-flyway-${env}'
          image: apiImage
          resources: {
            cpu: json('0.5')
            memory: '1Gi'
          }
          env: [
            { name: 'SPRING_PROFILES_ACTIVE', value: 'prod,migrate' }
            { name: 'TZ', value: 'Asia/Kolkata' }
            { name: 'DB_HOST', value: dbHost }
            { name: 'DB_USER', value: 'sn_migrate' }
            { name: 'DB_PASSWORD', secretRef: 'db-migrate-password' }
            { name: 'FLYWAY_USER', value: 'sn_migrate' }
            { name: 'FLYWAY_PASSWORD', secretRef: 'db-migrate-password' }
            { name: 'APPLICATIONINSIGHTS_ROLE_NAME', value: 'sn-migrate' }
            { name: 'APPLICATIONINSIGHTS_CONNECTION_STRING', value: appInsightsConnectionString }
          ]
        }
      ]
    }
  }
}

output jobName string = flywayJob.name
output jobId string = flywayJob.id
