// notifyTelegram.groovy
// Sends build notification to Telegram via self-hosted Bot API.
//
// Usage:
//   notifyTelegram(service: 'identity', tag: env.IMG_TAG)
//   notifyTelegram(service: 'frontend', tag: env.IMG_TAG, extra: 'App: student')

import ru.adapstory.jenkins.Constants

def call(Map config = [:]) {
    def service = config.service ?: 'unknown'
    def tag = config.tag ?: env.IMG_TAG ?: ''
    def extra = config.extra ?: ''

    script {
        def status = currentBuild.currentResult ?: 'UNKNOWN'
        def emoji = (status == 'SUCCESS') ? '%E2%9C%85' : '%E2%9D%8C'

        def text = "${emoji} *Deploy ${service}*%0AStatus: *${status}*"
        if (tag) {
            text += "%0ATag: %60${tag}%60"
        }
        if (extra) {
            text += "%0A${extra}"
        }
        text += "%0ABuild: [%23${env.BUILD_NUMBER}](${env.BUILD_URL})"

        withAdapstoryCredentials('telegram') { creds ->
            container('git') {
                catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
                    sh """
                        apk add --no-cache curl >/dev/null 2>&1 || true
                        curl -s --connect-timeout 10 --max-time 30 \
                            -X POST "${Constants.TELEGRAM_API}/bot${creds.botToken}/sendMessage" \
                            -d chat_id="${creds.chatId}" \
                            -d parse_mode="Markdown" \
                            -d text="${text}" || true
                    """
                }
            }
        }
    }
}
