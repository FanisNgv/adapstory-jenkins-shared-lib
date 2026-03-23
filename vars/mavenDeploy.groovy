// mavenDeploy.groovy
// Deploys Maven artifacts to Nexus (primary, blocking) + GitHub Packages (fallback, non-blocking).
//
// Usage:
//   mavenDeploy(service: 'identity')
//   mavenDeploy(service: 'shared-libs', workDir: 'adapstory-shared-libs')

def call(Map config = [:]) {
    def service = config.service ?: ''
    def workDir = config.workDir ?: 'service'
    def repoName = config.repoName ?: "adapstory-${service}"

    // Primary: Nexus (blocking)
    stage('Deploy to Nexus') {
        container('maven') {
            dir(workDir) {
                sh 'mvn deploy -DskipTests -B'
            }
        }
    }

    // Fallback: GitHub Packages (non-blocking)
    stage('Deploy to GitHub Packages') {
        container('maven') {
            dir(workDir) {
                catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
                    sh """
                        mvn deploy -DskipTests -B \
                          -DaltDeploymentRepository=github::https://maven.pkg.github.com/adapstory/${repoName} \
                          -DaltSnapshotDeploymentRepository=github::https://maven.pkg.github.com/adapstory/${repoName}
                    """
                }
            }
        }
    }
}
