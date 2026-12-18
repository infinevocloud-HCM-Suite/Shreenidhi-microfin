@description('Azure region for managed identities')
param location string

@description('Environment name (e.g. prod)')
param env string

@description('Standard tags applied to every resource')
param tags object

resource appIdentity 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = {
  name: 'id-sn-app-${env}'
  location: location
  tags: tags
}

resource mysqlDirIdentity 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = {
  name: 'id-sn-mysql-dir-${env}'
  location: location
  tags: tags
}

resource githubIdentity 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = {
  name: 'id-sn-github-${env}'
  location: location
  tags: tags
}

resource githubProdLegacyCred 'Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials@2023-01-31' = {
  parent: githubIdentity
  name: 'github-production'
  properties: {
    issuer: 'https://token.actions.githubusercontent.com'
    subject: 'repo:infinevocloud-HCM-Suite/Shreenidhi-microfin:environment:production'
    audiences: [
      'api://AzureADTokenExchange'
    ]
  }
}

resource githubMainLegacyCred 'Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials@2023-01-31' = {
  parent: githubIdentity
  name: 'github-main-legacy-org'
  properties: {
    issuer: 'https://token.actions.githubusercontent.com'
    subject: 'repo:infinevocloud-HCM-Suite/Shreenidhi-microfin:ref:refs/heads/main'
    audiences: [
      'api://AzureADTokenExchange'
    ]
  }
}

resource githubProdPlatformCred 'Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials@2023-01-31' = {
  parent: githubIdentity
  name: 'github-production-platform'
  properties: {
    issuer: 'https://token.actions.githubusercontent.com'
    subject: 'repo:Infinevo-Platform/Shreenidhi-microfin:environment:production'
    audiences: [
      'api://AzureADTokenExchange'
    ]
  }
}

resource githubMainPlatformCred 'Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials@2023-01-31' = {
  parent: githubIdentity
  name: 'github-main-platform'
  properties: {
    issuer: 'https://token.actions.githubusercontent.com'
    subject: 'repo:Infinevo-Platform/Shreenidhi-microfin:ref:refs/heads/main'
    audiences: [
      'api://AzureADTokenExchange'
    ]
  }
}

output appIdentityId string = appIdentity.id
output appIdentityPrincipalId string = appIdentity.properties.principalId
output appIdentityClientId string = appIdentity.properties.clientId
output mysqlDirIdentityId string = mysqlDirIdentity.id
output githubIdentityId string = githubIdentity.id
output githubIdentityPrincipalId string = githubIdentity.properties.principalId
