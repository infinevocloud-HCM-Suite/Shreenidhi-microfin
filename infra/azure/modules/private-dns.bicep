@description('Resource id of vnet-sn-prod linked to these Private DNS zones')
param vnetId string

@description('Name of the virtual network for link naming')
param vnetName string

@description('Deploy Key Vault Private DNS zone (only needed when deployKvPrivateEndpoint is true)')
param deployKvDnsZone bool = false

@description('Standard tags applied to every resource')
param tags object

// Private DNS zones always use global location and hold A records only (zero customer data).
var zoneLocation = 'global'

resource mysqlZone 'Microsoft.Network/privateDnsZones@2020-06-01' = {
  name: 'privatelink.mysql.database.azure.com'
  location: zoneLocation
  tags: tags
}

resource mysqlZoneLink 'Microsoft.Network/privateDnsZones/virtualNetworkLinks@2020-06-01' = {
  parent: mysqlZone
  name: 'link-${vnetName}'
  location: zoneLocation
  tags: tags
  properties: {
    registrationEnabled: false
    virtualNetwork: {
      id: vnetId
    }
  }
}

resource kvZone 'Microsoft.Network/privateDnsZones@2020-06-01' = if (deployKvDnsZone) {
  name: 'privatelink.vaultcore.azure.net'
  location: zoneLocation
  tags: tags
}

resource kvZoneLink 'Microsoft.Network/privateDnsZones/virtualNetworkLinks@2020-06-01' = if (deployKvDnsZone) {
  parent: kvZone
  name: 'link-${vnetName}'
  location: zoneLocation
  tags: tags
  properties: {
    registrationEnabled: false
    virtualNetwork: {
      id: vnetId
    }
  }
}

output mysqlZoneId string = mysqlZone.id
output kvZoneId string = deployKvDnsZone ? kvZone.id : ''
