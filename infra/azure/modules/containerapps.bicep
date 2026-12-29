@description('Azure region for Container Apps')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Existing Log Analytics workspace name in this resource group')
param logAnalyticsName string

@description('Application Insights connection string')
param appInsightsConnectionString string

@description('Container Registry login server')
param acrLoginServer string

@description('Key Vault URI holding runtime secrets (ends with trailing slash)')
param keyVaultUri string

@description('User-assigned managed identity resource id')
param appIdentityId string

@description('User-assigned managed identity client id for DefaultAzureCredential (T-29)')
param appIdentityClientId string

@description('Blob storage account name holding private customer files (T-29)')
param storageName string

@description('Container image reference')
param apiImage string

@description('Bootstrap mode disables health probes while placeholder image is deployed')
param bootstrap bool = false

@description('API container vCPU')
param apiCpu string = '0.5'

@description('API container memory')
param apiMemory string = '1Gi'

@description('Custom API hostname, or empty before DNS setup')
param apiHost string = ''

@description('Primary MySQL FQDN')
param dbHost string

@description('Read-replica MySQL FQDN')
param reportDbHost string

@description('Comma-separated allowed CORS origins (empty before DNS setup)')
param corsAllowedOrigins string = ''

@description('SMTP host for outbound mail (T-26)')
param mailHost string = ''

@description('SMTP port for outbound mail (T-26)')
param mailPort string = '587'

@description('SMTP username for outbound mail (T-26)')
param mailUsername string = ''

@description('Minimum accepted Android app versionCode; the pipeline raises it per release and an admin deploy passes the live value (T-30 rules 23, 27)')
param appMinVersionCode string = '0'

@description('Where the app build downloads the current APK (empty before DNS setup)')
param appDownloadUrl string = ''

@description('Container Apps Environment subnet resource id inside vnet-sn-prod')
param caeSubnetId string

@description('Standard tags applied to every resource')
param tags object

resource logAnalytics 'Microsoft.OperationalInsights/workspaces@2023-09-01' existing = {
  name: logAnalyticsName
}

resource containerAppEnv 'Microsoft.App/managedEnvironments@2024-03-01' = {
  name: 'cae-sn-${env}'
  location: location
  tags: tags
  properties: {
    infrastructureResourceGroup: 'rg-sn-${env}-cae-infra'
    vnetConfiguration: {
      infrastructureSubnetId: caeSubnetId
      internal: false
    }
    appLogsConfiguration: {
      destination: 'log-analytics'
      logAnalyticsConfiguration: {
        customerId: logAnalytics.properties.customerId
        sharedKey: logAnalytics.listKeys().primarySharedKey
      }
    }
    workloadProfiles: [
      {
        name: 'Consumption'
        workloadProfileType: 'Consumption'
      }
    ]
  }
}

var kvBase = '${keyVaultUri}secrets'
var isAcrImage = !bootstrap && startsWith(apiImage, acrLoginServer)

var probes = bootstrap
  ? []
  : [
      {
        type: 'Startup'
        httpGet: {
          path: '/actuator/health/liveness'
          port: 8080
        }
        periodSeconds: 10
        failureThreshold: 30
        timeoutSeconds: 5
      }
      {
        type: 'Liveness'
        httpGet: {
          path: '/actuator/health/liveness'
          port: 8080
        }
        periodSeconds: 30
        failureThreshold: 3
        timeoutSeconds: 5
      }
      {
        type: 'Readiness'
        httpGet: {
          path: '/actuator/health/readiness'
          port: 8080
        }
        periodSeconds: 10
        failureThreshold: 3
        timeoutSeconds: 5
      }
    ]

resource apiApp 'Microsoft.App/containerApps@2024-03-01' = {
  name: 'ca-sn-api-${env}'
  location: location
  tags: tags
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${appIdentityId}': {}
    }
  }
  properties: {
    managedEnvironmentId: containerAppEnv.id
    workloadProfileName: 'Consumption'
    configuration: {
      activeRevisionsMode: 'Multiple'
      ingress: {
        external: true
        targetPort: 8080
        allowInsecure: false
        transport: 'auto'
        customDomains: empty(apiHost)
          ? []
          : [
              {
                name: apiHost
                bindingType: 'Auto'
              }
            ]
      }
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
          name: 'db-app-password'
          keyVaultUrl: '${kvBase}/db-app-password'
          identity: appIdentityId
        }
        {
          name: 'db-report-password'
          keyVaultUrl: '${kvBase}/db-report-password'
          identity: appIdentityId
        }
        {
          name: 'app-jwt-secret'
          keyVaultUrl: '${kvBase}/app-jwt-secret'
          identity: appIdentityId
        }
        {
          name: 'file-store-signing-key'
          keyVaultUrl: '${kvBase}/file-store-signing-key'
          identity: appIdentityId
        }
        {
          name: 'mail-password'
          keyVaultUrl: '${kvBase}/mail-password'
          identity: appIdentityId
        }
      ]
    }
    template: {
      containers: [
        {
          name: 'sn-api'
          image: apiImage
          resources: {
            cpu: json(apiCpu)
            memory: apiMemory
          }
          env: [
            { name: 'SPRING_PROFILES_ACTIVE', value: 'prod' }
            { name: 'TZ', value: 'Asia/Kolkata' }
            { name: 'DB_HOST', value: dbHost }
            { name: 'DB_USER', value: 'sn_app' }
            { name: 'DB_PASSWORD', secretRef: 'db-app-password' }
            // FLYWAY_* removed (T-30 rule 27): the app never migrates in production; only
            // caj-flyway-prod (modules/flyway-job.bicep) holds the sn_migrate credentials.
            { name: 'REPORT_DB_HOST', value: reportDbHost }
            { name: 'REPORT_DB_USER', value: 'sn_report' }
            { name: 'REPORT_DB_PASSWORD', secretRef: 'db-report-password' }
            { name: 'APP_JWT_SECRET', secretRef: 'app-jwt-secret' }
            { name: 'AZURE_CLIENT_ID', value: appIdentityClientId }
            { name: 'FILE_STORE_SIGNING_KEY', secretRef: 'file-store-signing-key' }
            { name: 'FILE_STORE_KIND', value: 'blob' }
            { name: 'FILE_STORE_BLOB_ENDPOINT', value: empty(storageName) ? '' : 'https://${storageName}.blob.${environment().suffixes.storage}' }
            { name: 'FILE_STORE_BLOB_CONTAINER', value: 'loan-docs' }
            { name: 'MAIL_PROVIDER', value: 'smtp' }
            { name: 'MAIL_HOST', value: mailHost }
            { name: 'MAIL_PORT', value: mailPort }
            { name: 'MAIL_USERNAME', value: mailUsername }
            { name: 'MAIL_PASSWORD', secretRef: 'mail-password' }
            { name: 'CORS_ALLOWED_ORIGINS', value: corsAllowedOrigins }
            // T-30 rules 23, 27, 29: version marker, minimum app version and download link live on
            // the revision, so a rollback brings that release's values back with it.
            { name: 'APP_VERSION', value: contains(apiImage, ':') ? last(split(apiImage, ':')) : apiImage }
            { name: 'APP_MIN_VERSION_CODE', value: appMinVersionCode }
            { name: 'APP_DOWNLOAD_URL', value: appDownloadUrl }
            { name: 'APPLICATIONINSIGHTS_CONNECTION_STRING', value: appInsightsConnectionString }
          ]
          probes: probes
        }
      ]
      scale: {
        minReplicas: 1
        maxReplicas: 2
        rules: [
          {
            name: 'http-scaler'
            http: {
              metadata: {
                concurrentRequests: '50'
              }
            }
          }
        ]
      }
    }
  }
}

output environmentId string = containerAppEnv.id
output containerAppId string = apiApp.id
output containerAppName string = apiApp.name
output fqdn string = apiApp.properties.configuration.ingress.fqdn
