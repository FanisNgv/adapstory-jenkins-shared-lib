// trivyScan.groovy
// Trivy security scan via server mode. Non-blocking for dev (catchError).
// Produces table output + JSON report artifact.
//
// Usage:
//   trivyScan(image: 'identity', tag: env.IMG_TAG)

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def image = config.image ?: error("trivyScan: 'image' is required")
    def tag = config.tag ?: env.IMG_TAG
    def fullImage = "${Constants.HARBOR_REGISTRY}/${image}:${tag}"

    container('trivy') {
        catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
            sh "trivy image --server \${TRIVY_SERVER_URL} --severity CRITICAL,HIGH --format table ${fullImage}"
            sh "trivy image --server \${TRIVY_SERVER_URL} --severity CRITICAL,HIGH --format json --output trivy-report.json ${fullImage}"
        }
    }

    archiveArtifacts artifacts: 'trivy-report.json', allowEmptyArchive: true
}
