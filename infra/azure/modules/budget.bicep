@description('Environment name (e.g. prod)')
param env string

@description('Monthly budget amount (no default; set at deploy time)')
param monthlyBudget int

@description('Action group that receives the budget alerts (ag-sn-<env>, its e-mails come from alertEmails)')
param actionGroupId string

@description('Budget start date (first day of month, YYYY-MM-01T00:00:00Z)')
param startDate string = '2026-12-01T00:00:00Z'


resource budget 'Microsoft.Consumption/budgets@2023-11-01' = {
  name: 'budget-sn-${env}'
  properties: {
    category: 'Cost'
    amount: monthlyBudget
    timeGrain: 'Monthly'
    timePeriod: {
      startDate: startDate
    }
    notifications: {
      Actual80Percent: {
        enabled: true
        operator: 'GreaterThan'
        threshold: 80
        thresholdType: 'Actual'
        contactEmails: []
        contactGroups: [
          actionGroupId
        ]
      }
      Actual100Percent: {
        enabled: true
        operator: 'GreaterThan'
        threshold: 100
        thresholdType: 'Actual'
        contactEmails: []
        contactGroups: [
          actionGroupId
        ]
      }
      Forecast100Percent: {
        enabled: true
        operator: 'GreaterThan'
        threshold: 100
        thresholdType: 'Forecasted'
        contactEmails: []
        contactGroups: [
          actionGroupId
        ]
      }
    }
  }
}
