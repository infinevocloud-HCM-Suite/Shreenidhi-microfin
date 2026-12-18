@description('Azure region for Static Web App (eastasia by default as India is unavailable)')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Custom web hostname, or empty before DNS setup')
param webHost string = ''

@description('True once Front Door owns the web custom domain (removes origin binding)')
param joinFrontDoor bool = false

@description('Standard tags applied to every resource')
param tags object

resource staticWebApp 'Microsoft.Web/staticSites@2023-12-01' = {
  name: 'swa-sn-web-${env}'
  location: location
  tags: tags
  sku: {
    name: 'Standard'
    tier: 'Standard'
  }
  properties: {
    stagingEnvironmentPolicy: 'Disabled'
    allowConfigFileUpdates: true
  }
}

resource customDomain 'Microsoft.Web/staticSites/customDomains@2023-12-01' = if (!empty(webHost) && !joinFrontDoor) {
  parent: staticWebApp
  name: webHost
  properties: {}
}

output staticWebId string = staticWebApp.id
output staticWebName string = staticWebApp.name
output defaultHostname string = staticWebApp.properties.defaultHostname
