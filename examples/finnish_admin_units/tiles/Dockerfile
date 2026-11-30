FROM tomcat:jdk21-openjdk
ENV CATALINA_OUT=/dev/stdout
# stage/features is produced by build.sh (the reference webapp plus the tiles modules)
COPY stage/features /usr/local/tomcat/webapps/features
EXPOSE 8080
CMD ["catalina.sh", "run"]
