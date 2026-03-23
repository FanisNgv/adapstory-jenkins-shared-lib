// withAdapstoryCredentials.groovy
// Abstraction for accessing secrets.
// Primary: Jenkins Vault Plugin → Vault path secret/ci/jenkins/{type}
// Fallback: Jenkins Credential Store (if Vault is unavailable)
//
// Usage:
//   withAdapstoryCredentials('github') { creds ->
//       // creds.username, creds.token
//   }
//   withAdapstoryCredentials('nexus') { creds ->
//       // creds.username, creds.password
//   }
//   withAdapstoryCredentials('cosign') { creds ->
//       // creds.privateKey (file path), creds.password
//   }
//   withAdapstoryCredentials('telegram') { creds ->
//       // creds.botToken, creds.chatId
//   }

import ru.adapstory.jenkins.Constants

def call(String type, Closure body) {
    // Try Vault first, fallback to Jenkins credentials
    try {
        useVaultCredentials(type, body)
    } catch (Exception vaultEx) {
        echo "Vault credentials unavailable for '${type}': ${vaultEx.message}. Falling back to Jenkins Credential Store."
        useJenkinsCredentials(type, body)
    }
}

private void useVaultCredentials(String type, Closure body) {
    def vaultPaths = [
        'github':   Constants.VAULT_PATH_GITHUB,
        'nexus':    Constants.VAULT_PATH_NEXUS,
        'harbor':   Constants.VAULT_PATH_HARBOR,
        'ghcr':     Constants.VAULT_PATH_GHCR,
        'cosign':   Constants.VAULT_PATH_COSIGN,
        'telegram': Constants.VAULT_PATH_TELEGRAM,
    ]

    def path = vaultPaths[type]
    if (!path) {
        error "Unknown credential type: ${type}. Valid: ${vaultPaths.keySet()}"
    }

    // Jenkins HashiCorp Vault Plugin syntax
    def configuration = [
        vaultUrl: 'https://vault.adapstory.com',
        engineVersion: 2
    ]

    def secrets = []
    switch (type) {
        case 'github':
            secrets = [
                [path: path, secretValues: [
                    [envVar: 'VAULT_GH_USERNAME', vaultKey: 'username'],
                    [envVar: 'VAULT_GH_TOKEN', vaultKey: 'token']
                ]]
            ]
            withVault(configuration: configuration, vaultSecrets: secrets) {
                body([username: env.VAULT_GH_USERNAME, token: env.VAULT_GH_TOKEN])
            }
            break
        case 'nexus':
            secrets = [
                [path: path, secretValues: [
                    [envVar: 'VAULT_NEXUS_USER', vaultKey: 'username'],
                    [envVar: 'VAULT_NEXUS_PASS', vaultKey: 'password']
                ]]
            ]
            withVault(configuration: configuration, vaultSecrets: secrets) {
                body([username: env.VAULT_NEXUS_USER, password: env.VAULT_NEXUS_PASS])
            }
            break
        case 'harbor':
            secrets = [
                [path: path, secretValues: [
                    [envVar: 'VAULT_HARBOR_USER', vaultKey: 'username'],
                    [envVar: 'VAULT_HARBOR_PASS', vaultKey: 'password']
                ]]
            ]
            withVault(configuration: configuration, vaultSecrets: secrets) {
                body([username: env.VAULT_HARBOR_USER, password: env.VAULT_HARBOR_PASS])
            }
            break
        case 'ghcr':
            secrets = [
                [path: path, secretValues: [
                    [envVar: 'VAULT_GHCR_TOKEN', vaultKey: 'token']
                ]]
            ]
            withVault(configuration: configuration, vaultSecrets: secrets) {
                body([token: env.VAULT_GHCR_TOKEN])
            }
            break
        case 'cosign':
            secrets = [
                [path: path, secretValues: [
                    [envVar: 'VAULT_COSIGN_KEY', vaultKey: 'private-key'],
                    [envVar: 'VAULT_COSIGN_PASS', vaultKey: 'password']
                ]]
            ]
            withVault(configuration: configuration, vaultSecrets: secrets) {
                // Write key to temp file for cosign CLI
                def keyFile = "${env.WORKSPACE}/.cosign-key.pem"
                writeFile file: keyFile, text: env.VAULT_COSIGN_KEY
                body([privateKey: keyFile, password: env.VAULT_COSIGN_PASS])
            }
            break
        case 'telegram':
            secrets = [
                [path: path, secretValues: [
                    [envVar: 'VAULT_TG_BOT_TOKEN', vaultKey: 'bot-token'],
                    [envVar: 'VAULT_TG_CHAT_ID', vaultKey: 'chat-id']
                ]]
            ]
            withVault(configuration: configuration, vaultSecrets: secrets) {
                body([botToken: env.VAULT_TG_BOT_TOKEN, chatId: env.VAULT_TG_CHAT_ID])
            }
            break
    }
}

private void useJenkinsCredentials(String type, Closure body) {
    switch (type) {
        case 'github':
            withCredentials([
                usernamePassword(credentialsId: Constants.CRED_GITHUB,
                    usernameVariable: 'GH_USER', passwordVariable: 'GH_TOKEN'),
                string(credentialsId: Constants.CRED_GITHUB_PACKAGES, variable: 'GITHUB_TOKEN')
            ]) {
                body([username: env.GH_USER, token: env.GH_TOKEN, packagesToken: env.GITHUB_TOKEN])
            }
            break
        case 'nexus':
            withCredentials([
                usernamePassword(credentialsId: Constants.CRED_NEXUS,
                    usernameVariable: 'NEXUS_USER', passwordVariable: 'NEXUS_PASS')
            ]) {
                body([username: env.NEXUS_USER, password: env.NEXUS_PASS])
            }
            break
        case 'cosign':
            withCredentials([
                file(credentialsId: Constants.CRED_COSIGN_KEY, variable: 'COSIGN_KEY'),
                string(credentialsId: Constants.CRED_COSIGN_PASS, variable: 'COSIGN_PASSWORD')
            ]) {
                body([privateKey: env.COSIGN_KEY, password: env.COSIGN_PASSWORD])
            }
            break
        case 'telegram':
            withCredentials([
                string(credentialsId: Constants.CRED_TELEGRAM_TOKEN, variable: 'TG_TOKEN'),
                string(credentialsId: Constants.CRED_TELEGRAM_CHAT, variable: 'TG_CHAT')
            ]) {
                body([botToken: env.TG_TOKEN, chatId: env.TG_CHAT])
            }
            break
        default:
            // For harbor/ghcr — credentials are in docker config secrets mounted in pod
            echo "No Jenkins fallback for '${type}' — using mounted Docker config"
            body([:])
    }
}
