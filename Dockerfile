# Build context: public/selfhosted/assemblies/nexus-repository-core/target/assembly
FROM eclipse-temurin:25-jre

# User id and data path match the sonatype/nexus3 image, to make switching easier.
RUN groupadd --gid 200 nexus \
  && useradd --uid 200 --gid nexus --home-dir /nexus-data --no-create-home --shell /usr/sbin/nologin nexus \
  && install -d -o nexus -g nexus /nexus-data

COPY . /opt/package-hub

ENV KARAF_DATA=/nexus-data
VOLUME /nexus-data
EXPOSE 8081
USER nexus
CMD ["/opt/package-hub/bin/nexus", "run"]
