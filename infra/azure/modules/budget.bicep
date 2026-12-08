@description('Environment name (e.g. prod)')
param env string

@description('Monthly budget amount (no default; set at deploy time)')
param monthlyBudget int

@description('Comma-separated alert email addresses')
param alertEmails string

@description('Budget start date (first day of month, YYYY-MM-01T00:00:00Z)')
param startDate string = '2026-12-01T00:00:00Z'

var emailList = empty(trim(alertEmails)) ? [] : map(split(alertEmails, ','), e => trim(e))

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
        contactEmails: emailList
      }
      Actual100Percent: {
        enabled: true
        operator: 'GreaterThan'
        threshold: 100
        thresholdType: 'Actual'
        contactEmails: emailList
      }
      Forecast100Percent: {
        enabled: true
        operator: 'GreaterThan'
        threshold: 100
        thresholdType: 'Forecasted'
        contactEmails: emailList
      }
    }
  }
}
