# NextStop on a cloud host (e.g. Render). Builds the Java program and starts the website.
# The host gives the port in $PORT and adds HTTPS in front, so WebServer runs in "cloud mode".
FROM eclipse-temurin:17-jdk
WORKDIR /app
COPY . .
RUN mkdir -p out && javac --release 17 -d out src/smarttransit/*.java src/nextstop/*.java \
    && cp seed/*.txt data/
# Malaysia time, so service hours and the Friday prayer pause are right
CMD ["java", "-Duser.timezone=Asia/Kuala_Lumpur", "-cp", "out", "smarttransit.Main", "web"]
