@description('Azure region for alert rules')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Comma-separated alert email addresses')
param alertEmails string

@description('Application Insights resource id')
param appInsightsId string

@description('Log Analytics workspace resource id (for Activity Log query alerts)')
param logAnalyticsId string

@description('Container App resource id')
param containerAppId string

@description('Primary MySQL resource id')
param mysqlPrimaryId string

@description('Provision replica lag alert only when deployReplica is true')
param deployReplica bool = false

@description('Replica MySQL resource id (when deployReplica is true)')
param mysqlReplicaId string = ''

@description('Shared Log Analytics workspace id holding subscription Activity Logs (law-infinevo-shared)')
param sharedLogAnalyticsId string = ''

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

var firewallQuery = '''
let writes = AzureActivity
| where ResourceGroup =~ '${resourceGroup().name}'
| where OperationNameValue =~ 'Microsoft.DBforMySQL/flexibleServers/firewallRules/write'
| where ActivityStatusValue =~ 'Success'
| extend ruleName = tostring(split(ResourceId, '/')[-1])
| where ruleName startswith 'admin-'
| summarize lastWrite = max(TimeGenerated) by ResourceId, ruleName;
let deletes = AzureActivity
| where ResourceGroup =~ '${resourceGroup().name}'
| where OperationNameValue =~ 'Microsoft.DBforMySQL/flexibleServers/firewallRules/delete'
| where ActivityStatusValue =~ 'Success'
| summarize lastDelete = max(TimeGenerated) by ResourceId;
writes
| join kind=leftouter deletes on ResourceId
| where isnull(lastDelete) or lastWrite > lastDelete
| where lastWrite < ago(12h)
'''

resource firewallOpenAlert 'Microsoft.Insights/scheduledQueryRules@2023-03-15-preview' = {
  name: 'alert-sn-db-firewall-open'
  location: location
  tags: tags
  properties: {
    description: 'Nightly check for temporary admin MySQL firewall rules left open longer than 12 hours'
    severity: 2
    enabled: true
    evaluationFrequency: 'P1D'
    windowSize: 'P2D'
    scopes: [
      empty(sharedLogAnalyticsId) ? logAnalyticsId : sharedLogAnalyticsId
    ]
    criteria: {
      allOf: [
        {
          query: firewallQuery
          timeAggregation: 'Count'
          operator: 'GreaterThan'
          threshold: 0
          failingPeriods: {
            numberOfEvaluationPeriods: 1
            minFailingPeriodsToAlert: 1
          }
        }
      ]
    }
    actions: {
      actionGroups: [
        actionGroup.id
      ]
    }
  }
}

output actionGroupId string = actionGroup.id
