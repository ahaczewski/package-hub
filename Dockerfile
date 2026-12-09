# Build context: public/selfhosted/assemblies/nexus-repository-core/target/assembly
FROM eclipse-temurin:25-jre

# User id, data path and the /opt/sonatype paths match the sonatype/nexus3 image, so scripts and
# mounts written for it keep working.
RUN groupadd --gid 200 nexus \
  && useradd --uid 200 --gid nexus --home-dir /nexus-data --no-create-home --shell /usr/sbin/nologin nexus \
  && install -d -o nexus -g nexus /nexus-data \
  && mkdir -p /opt/sonatype/sonatype-work \
  && ln -s /opt/package-hub /opt/sonatype/nexus \
  && ln -s /nexus-data /opt/sonatype/sonatype-work/nexus3

COPY . /opt/package-hub

ENV KARAF_DATA=/nexus-data
VOLUME /nexus-data
EXPOSE 8081
USER nexus
CMD ["/opt/package-hub/bin/nexus", "run"]
