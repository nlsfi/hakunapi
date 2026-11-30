# Build context is the repository root, see docker-compose.kunta.yml
FROM maven:3.9.6-eclipse-temurin-21-alpine AS build
WORKDIR /build
COPY pom.xml /build/
COPY src /build/src
COPY src-community /build/src-community
COPY webapp-jakarta /build/webapp-jakarta

RUN --mount=type=cache,target=/root/.m2/repository \
    --mount=type=secret,id=maven_settings,target=/root/.m2/settings.xml \
    mvn -DskipTests -pl webapp-jakarta/hakunapi-simple-webapp-jakarta,src-community/hakunapi-tiles-servlet-jakarta,src-community/hakunapi-tiles-source-vectortile -am package

# The reference webapp plus the tiles modules, found through ServiceLoader
RUN mkdir /features && cd /features \
    && unzip -q /build/webapp-jakarta/hakunapi-simple-webapp-jakarta/target/features.war \
    && cp /build/src-community/hakunapi-tiles-core/target/hakunapi-tiles-core-*-SNAPSHOT.jar \
          /build/src-community/hakunapi-tiles-servlet-jakarta/target/hakunapi-tiles-servlet-jakarta-*-SNAPSHOT.jar \
          /build/src-community/hakunapi-tiles-source-vectortile/target/hakunapi-tiles-source-vectortile-*-SNAPSHOT.jar \
          WEB-INF/lib/

FROM tomcat:jdk21-openjdk
ENV CATALINA_OUT=/dev/stdout
COPY --from=build /features /usr/local/tomcat/webapps/features
EXPOSE 8080
CMD ["catalina.sh", "run"]
