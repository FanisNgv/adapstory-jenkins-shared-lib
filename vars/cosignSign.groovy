// cosignSign.groovy
// Signs Docker image with Cosign. Non-blocking (catchError).
// Downloads cosign binary into git container (official image is distroless).
//
// Usage:
//   cosignSign(image: 'identity', tag: env.IMG_TAG)

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def image = config.image ?: error("cosignSign: 'image' is required")
    def tag = config.tag ?: env.IMG_TAG
    def fullImage = "${Constants.HARBOR_REGISTRY}/${image}:${tag}"

    container('git') {
        catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
            withAdapstoryCredentials('cosign') { creds ->
                sh """
                    apk add --no-cache curl >/dev/null 2>&1 || true
                    curl -sfL https://github.com/sigstore/cosign/releases/download/${Constants.VER_COSIGN}/cosign-linux-amd64 \
                        -o /tmp/cosign && chmod +x /tmp/cosign
                    COSIGN_REPOSITORY=${Constants.COSIGN_SIGNATURES_REPO} \
                    DOCKER_CONFIG=/home/git/.docker \
                    NO_PROXY=${Constants.NO_PROXY} \
                    COSIGN_PASSWORD=${creds.password} /tmp/cosign sign --key ${creds.privateKey} \
                        --tlog-upload=false --yes \
                        ${fullImage}
                """
            }
        }
    }
}
