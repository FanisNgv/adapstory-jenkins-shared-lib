// sbomGenerate.groovy
// Generates SBOM in spdx-json + cyclonedx-json formats via Trivy. Non-blocking.
//
// Usage:
//   sbomGenerate(image: 'identity', tag: env.IMG_TAG)
//   sbomGenerate(image: 'identity', tag: env.IMG_TAG, tool: 'syft')  // use Syft instead

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def image = config.image ?: error("sbomGenerate: 'image' is required")
    def tag = config.tag ?: env.IMG_TAG
    def fullImage = "${Constants.HARBOR_REGISTRY}/${image}:${tag}"
    def tool = config.tool ?: 'trivy'

    if (tool == 'syft') {
        generateWithSyft(fullImage)
    } else {
        generateWithTrivy(fullImage)
    }

    archiveArtifacts artifacts: 'sbom*.json', allowEmptyArchive: true
}

private void generateWithTrivy(String fullImage) {
    container('trivy') {
        catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
            sh """
                trivy image --server \${TRIVY_SERVER_URL} --format cyclonedx \
                    --output sbom.cdx.json ${fullImage}
                trivy image --server \${TRIVY_SERVER_URL} --format spdx-json \
                    --output sbom.spdx.json ${fullImage}
                echo "SBOM files:"; ls -lh sbom*.json
            """
        }
    }
}

private void generateWithSyft(String fullImage) {
    container('git') {
        catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
            sh """
                apk add --no-cache curl >/dev/null 2>&1 || true
                curl -sfL https://github.com/anchore/syft/releases/download/${Constants.VER_SYFT}/syft_${Constants.VER_SYFT.replaceFirst('v','')}_linux_amd64.tar.gz \
                    | tar xz -C /tmp syft
                DOCKER_CONFIG=/home/git/.docker \
                SYFT_REGISTRY_AUTH_AUTHORITY=harbor.adapstory.com \
                NO_PROXY=${Constants.NO_PROXY} \
                /tmp/syft ${fullImage} \
                    --output spdx-json=sbom.spdx.json \
                    --output cyclonedx-json=sbom.cdx.json \
                    --output table
            """
        }
    }
}
