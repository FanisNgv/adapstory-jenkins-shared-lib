package ru.adapstory.jenkins

import groovy.transform.ToString

@ToString
class PipelineConfig implements Serializable {
    String service
    String type           // java | frontend | keycloak | docker | python | lib
    boolean mavenDeps     // 3-phase Maven dependency install
    List<String> deploy   // environments to auto-deploy to
    boolean dast          // ZAP DAST scan
    boolean skipTests
    boolean skipChecks
    String resourceProfile // light | heavy (Kaniko memory)
    String gitBranch
    String tag            // explicit tag override
    String appName        // for frontend monorepo (student/admin/landing)
    String dockerContext  // custom docker context path
    String dockerfile     // custom Dockerfile path
    Map<String, Object> extra // extension point for pipeline-specific config

    static PipelineConfig fromMap(Map config) {
        def pc = new PipelineConfig()
        pc.service = config.service ?: ''
        pc.type = config.type ?: 'java'
        pc.mavenDeps = config.containsKey('mavenDeps') ? config.mavenDeps : (pc.type == 'java')
        pc.deploy = config.deploy ?: []
        pc.dast = config.dast ?: false
        pc.skipTests = config.skipTests ?: false
        pc.skipChecks = config.skipChecks ?: false
        pc.resourceProfile = config.resourceProfile ?: 'light'
        pc.gitBranch = config.gitBranch ?: 'main'
        pc.tag = config.tag ?: ''
        pc.appName = config.appName ?: ''
        pc.dockerContext = config.dockerContext ?: ''
        pc.dockerfile = config.dockerfile ?: ''
        pc.extra = config.extra ?: [:]
        return pc
    }
}
