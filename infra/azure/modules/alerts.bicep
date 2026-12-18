@description('Azure region for alert rules')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Comma-separated alert email addresses')
param alertEmails string

@description('Application Insights resource id')
param appInsightsId string

@description('Container App resource id')
param containerAppId string

@description('Primary MySQL resource id')
param mysqlPrimaryId string

@description('Provision replica lag alert only when deployReplica is true')
param deployReplica bool = false

@description('Replica MySQL resource id (when deployReplica is true)')
param mysqlReplicaId string = ''

@description('API hostname for availability tests, or empty before DNS setup')
param apiHost string = ''

@description('Web hostname for availability tests, or empty before DNS setup')
param webHost string = ''

@description('Standard tags applied to every resource')
param tags object

var emailList = empty(trim(alertEmails)) ? [] : map(split(alertEmails, ','), e => trim(e))

resource actionGroup 'Microsoft.Insights/actionGroups@2023-01-01' = {
  name: 'ag-sn-${env}'
  location: 'Global'
  tags: tags
  properties: {
    groupShortName: 'sn-${env}'
    enabled: true
    emailReceivers: [
      for (email, idx) in emailList: {
        name: 'admin-${idx}'
        emailAddress: email
        useCommonAlertSchema: true
      }
    ]
  }
}

var testLocations = [
  { Id: 'apac-sg-sin-azr' }
  { Id: 'emea-nl-ams-azr' }
  { Id: 'us-ca-sjc-azr' }
]

resource apiAvailabilityTest 'Microsoft.Insights/webtests@2022-06-15' = if (!empty(apiHost)) {
  name: 'wt-sn-api-${env}'
  location: location
  tags: union(tags, { 'hidden-link:${appInsightsId}': 'Resource' })
  kind: 'standard'
  properties: {
    SyntheticMonitorId: 'wt-sn-api-${env}'
    Name: 'wt-sn-api-${env}'
    Enabled: true
    Frequency: 300
    Timeout: 30
    Kind: 'standard'
    RetryEnabled: true
    Locations: testLocations
    Request: {
      RequestUrl: 'https://${apiHost}/actuator/health/readiness'
      HttpVerb: 'GET'
    }
    ValidationRules: {
      ExpectedHttpStatusCode: 200
      SSLCheck: true
      SSLCertRemainingLifetimeCheck: 7
    }
  }
}

resource apiDownAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = if (!empty(apiHost)) {
  name: 'alert-sn-api-down'
  location: 'Global'
  tags: tags
  properties: {
    severity: 0
    enabled: true
    scopes: [
      apiAvailabilityTest.id
      appInsightsId
    ]
    evaluationFrequency: 'PT1M'
    windowSize: 'PT5M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.WebtestLocationAvailabilityCriteria'
      webTestId: apiAvailabilityTest.id
      componentId: appInsightsId
      failedLocationCount: 2
    }
    actions: [
      { actionGroupId: actionGroup.id }
    ]
  }
}

resource webAvailabilityTest 'Microsoft.Insights/webtests@2022-06-15' = if (!empty(webHost)) {
  name: 'wt-sn-web-${env}'
  location: location
  tags: union(tags, { 'hidden-link:${appInsightsId}': 'Resource' })
  kind: 'standard'
  properties: {
    SyntheticMonitorId: 'wt-sn-web-${env}'
    Name: 'wt-sn-web-${env}'
    Enabled: true
    Frequency: 300
    Timeout: 30
    Kind: 'standard'
    RetryEnabled: true
    Locations: testLocations
    Request: {
      RequestUrl: 'https://${webHost}/'
      HttpVerb: 'GET'
    }
    ValidationRules: {
      ExpectedHttpStatusCode: 200
      SSLCheck: true
      SSLCertRemainingLifetimeCheck: 7
    }
  }
}

resource webDownAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = if (!empty(webHost)) {
  name: 'alert-sn-web-down'
  location: 'Global'
  tags: tags
  properties: {
    severity: 1
    enabled: true
    scopes: [
      webAvailabilityTest.id
      appInsightsId
    ]
    evaluationFrequency: 'PT1M'
    windowSize: 'PT5M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.WebtestLocationAvailabilityCriteria'
      webTestId: webAvailabilityTest.id
      componentId: appInsightsId
      failedLocationCount: 2
    }
    actions: [
      { actionGroupId: actionGroup.id }
    ]
  }
}

resource apiErrorsAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = {
  name: 'alert-sn-api-errors'
  location: 'Global'
  tags: tags
  properties: {
    severity: 1
    enabled: true
    scopes: [appInsightsId]
    evaluationFrequency: 'PT1M'
    windowSize: 'PT5M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.SingleResourceMultipleMetricCriteria'
      allOf: [
        {
          name: 'FailedRequests'
          metricName: 'requests/failed'
          operator: 'GreaterThan'
          threshold: 10
          timeAggregation: 'Count'
          criterionType: 'StaticThresholdCriterion'
        }
      ]
    }
    actions: [{ actionGroupId: actionGroup.id }]
  }
}

resource apiSlowAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = {
  name: 'alert-sn-api-slow'
  location: 'Global'
  tags: tags
  properties: {
    severity: 2
    enabled: true
    scopes: [appInsightsId]
    evaluationFrequency: 'PT5M'
    windowSize: 'PT15M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.SingleResourceMultipleMetricCriteria'
      allOf: [
        {
          name: 'RequestDuration'
          metricName: 'requests/duration'
          operator: 'GreaterThan'
          threshold: 2000
          timeAggregation: 'Average'
          criterionType: 'StaticThresholdCriterion'
        }
      ]
    }
    actions: [{ actionGroupId: actionGroup.id }]
  }
}

resource apiRestartsAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = {
  name: 'alert-sn-api-restarts'
  location: 'Global'
  tags: tags
  properties: {
    severity: 1
    enabled: true
    scopes: [containerAppId]
    evaluationFrequency: 'PT5M'
    windowSize: 'PT15M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.SingleResourceMultipleMetricCriteria'
      allOf: [
        {
          name: 'RestartCount'
          metricName: 'RestartCount'
          operator: 'GreaterThan'
          threshold: 3
          timeAggregation: 'Total'
          criterionType: 'StaticThresholdCriterion'
        }
      ]
    }
    actions: [{ actionGroupId: actionGroup.id }]
  }
}

resource dbStorageAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = {
  name: 'alert-sn-db-storage'
  location: 'Global'
  tags: tags
  properties: {
    severity: 1
    enabled: true
    scopes: [mysqlPrimaryId]
    evaluationFrequency: 'PT5M'
    windowSize: 'PT15M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.SingleResourceMultipleMetricCriteria'
      allOf: [
        {
          name: 'StoragePercent'
          metricName: 'storage_percent'
          operator: 'GreaterThan'
          threshold: 80
          timeAggregation: 'Maximum'
          criterionType: 'StaticThresholdCriterion'
        }
      ]
    }
    actions: [{ actionGroupId: actionGroup.id }]
  }
}

resource dbCpuAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = {
  name: 'alert-sn-db-cpu'
  location: 'Global'
  tags: tags
  properties: {
    severity: 2
    enabled: true
    scopes: [mysqlPrimaryId]
    evaluationFrequency: 'PT5M'
    windowSize: 'PT30M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.SingleResourceMultipleMetricCriteria'
      allOf: [
        {
          name: 'CpuPercent'
          metricName: 'cpu_percent'
          operator: 'GreaterThan'
          threshold: 80
          timeAggregation: 'Average'
          criterionType: 'StaticThresholdCriterion'
        }
      ]
    }
    actions: [{ actionGroupId: actionGroup.id }]
  }
}

resource dbReplicaLagAlert 'Microsoft.Insights/metricAlerts@2018-03-01' = if (deployReplica) {
  name: 'alert-sn-db-replica-lag'
  location: 'Global'
  tags: tags
  properties: {
    severity: 2
    enabled: true
    scopes: [mysqlReplicaId]
    evaluationFrequency: 'PT5M'
    windowSize: 'PT15M'
    criteria: {
      'odata.type': 'Microsoft.Azure.Monitor.SingleResourceMultipleMetricCriteria'
      allOf: [
        {
          name: 'ReplicationLag'
          metricName: 'replication_lag'
          operator: 'GreaterThan'
          threshold: 300
          timeAggregation: 'Maximum'
          criterionType: 'StaticThresholdCriterion'
        }
      ]
    }
    actions: [{ actionGroupId: actionGroup.id }]
  }
}

resource firewallOpenAlert 'Microsoft.Insights/activityLogAlerts@2020-10-01' = {
  name: 'alert-sn-db-firewall-open'
  location: 'Global'
  tags: tags
  properties: {
    description: 'Alert when any MySQL firewall rule write succeeds in this resource group (no shared workspace)'
    enabled: true
    scopes: [
      resourceGroup().id
    ]
    condition: {
      allOf: [
        {
          field: 'category'
          equals: 'Administrative'
        }
        {
          field: 'operationName'
          equals: 'Microsoft.DBforMySQL/flexibleServers/firewallRules/write'
        }
        {
          field: 'status'
          equals: 'Succeeded'
        }
      ]
    }
    actions: {
      actionGroups: [
        {
          actionGroupId: actionGroup.id
        }
      ]
    }
  }
}

output actionGroupId string = actionGroup.id
