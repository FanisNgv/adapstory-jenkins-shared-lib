package ru.adapstory.jenkins

import groovy.transform.ToString

@ToString
class ServiceConfig implements Serializable {
    String name
    String repo
    String type        // java | frontend | keycloak | docker | lib | python
    String image
    String valuesFile
    int port
    boolean mavenDeps
    String serviceUrl
    String appName     // for frontend monorepo filter
    String dockerContext
    String dockerfile

    static ServiceConfig fromMap(Map m) {
        def sc = new ServiceConfig()
        sc.name = m.name ?: ''
        sc.repo = m.repo ?: ''
        sc.type = m.type ?: 'java'
        sc.image = m.image ?: m.name ?: ''
        sc.valuesFile = m.valuesFile ?: ''
        sc.port = m.port ?: 8080
        sc.mavenDeps = m.mavenDeps ?: false
        sc.serviceUrl = m.serviceUrl ?: ''
        sc.appName = m.appName ?: ''
        sc.dockerContext = m.dockerContext ?: '.'
        sc.dockerfile = m.dockerfile ?: 'Dockerfile'
        return sc
    }
}
