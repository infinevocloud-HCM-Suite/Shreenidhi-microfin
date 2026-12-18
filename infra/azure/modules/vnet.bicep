@description('Azure region for virtual network and subnets')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Virtual network CIDR address space')
param vnetAddressPrefix string = '10.40.0.0/16'

@description('Container Apps Environment subnet CIDR (/23 recommended minimum)')
param caeSubnetPrefix string = '10.40.0.0/23'

@description('Private Endpoints subnet CIDR')
param peSubnetPrefix string = '10.40.3.0/24'

@description('Standard tags applied to every resource')
param tags object

var vnetName = 'vnet-sn-${env}'
var caeSubnetName = 'snet-sn-cae'
var peSubnetName = 'snet-sn-pe'

resource caeNsg 'Microsoft.Network/networkSecurityGroups@2023-11-01' = {
  name: 'nsg-${caeSubnetName}-${vnetName}'
  location: location
  tags: tags
  properties: {
    securityRules: []
  }
}

resource peNsg 'Microsoft.Network/networkSecurityGroups@2023-11-01' = {
  name: 'nsg-${peSubnetName}-${vnetName}'
  location: location
  tags: tags
  properties: {
    securityRules: []
  }
}

resource vnet 'Microsoft.Network/virtualNetworks@2023-11-01' = {
  name: vnetName
  location: location
  tags: tags
  properties: {
    addressSpace: {
      addressPrefixes: [
        vnetAddressPrefix
      ]
    }
    subnets: [
      {
        name: caeSubnetName
        properties: {
          addressPrefix: caeSubnetPrefix
          networkSecurityGroup: {
            id: caeNsg.id
          }
          serviceEndpoints: [
            {
              service: 'Microsoft.Storage'
              locations: [
                location
              ]
            }
            {
              service: 'Microsoft.KeyVault'
              locations: [
                location
              ]
            }
          ]
          delegations: [
            {
              name: 'delegation-aca'
              properties: {
                serviceName: 'Microsoft.App/environments'
              }
            }
          ]
        }
      }
      {
        name: peSubnetName
        properties: {
          addressPrefix: peSubnetPrefix
          privateEndpointNetworkPolicies: 'Disabled'
          networkSecurityGroup: {
            id: peNsg.id
          }
        }
      }
    ]
  }
}

output vnetId string = vnet.id
output vnetName string = vnet.name
output caeSubnetId string = vnet.properties.subnets[0].id
output peSubnetId string = vnet.properties.subnets[1].id
