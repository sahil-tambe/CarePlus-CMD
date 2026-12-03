.PHONY: all build run test package clean
all: run
build:
	mvn compile
run:
	mvn compile exec:java
test:
	mvn test
package:
	mvn package
clean:
	mvn clean
