FROM public.ecr.aws/amazonlinux/amazonlinux:2023-minimal
ARG RPM_ARCH=x86_64
ARG EMULATOR_VERSION=1.0.343
ADD https://downloads.aws.com/aws-emulator/packages/aws-emulator/LTS/aws-emulator-${EMULATOR_VERSION}-1-${RPM_ARCH}.rpm /tmp/aws-emulator.rpm
RUN rpm -i /tmp/aws-emulator.rpm && rm /tmp/aws-emulator.rpm \
  && mkdir -p /home/emulator && chown 1000:0 /home/emulator
ENV HOME=/home/emulator
USER 1000
EXPOSE 9297
ENTRYPOINT ["aws-emulator", "-b", "0.0.0.0"]
