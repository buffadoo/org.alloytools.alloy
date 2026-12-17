# Reference output for the C++ port (alloy-cpp)

This folder is not part of Alloy itself. It holds the Java tools that record how this Java Alloy reads Alloy models, so that the C++ port in `alloy-cpp` can be tested against it.

| File | What it does |
|---|---|
| `src/ParseTreePrinter.java` | Parses one `.als` file with the Java Alloy parser and prints the module, as described in `alloy-cpp/docs/parse-tree-format.md` |
| `record-java-parse-trees.sh` | Runs the printer on every model in `alloy-cpp/corpus/` and writes the results to `alloy-cpp/reference/java/parse-trees/` |

## Use

```bash
ALLOY_CPP=/path/to/alloy-cpp cpp-port-reference/record-java-parse-trees.sh
```

By default the script uses the jar this repository builds (`org.alloytools.alloy.dist/target/org.alloytools.alloy.dist.jar`, from `./gradlew build`). Set `ALLOY_JAR` to use another jar. Commit this folder before recording, so that `SOURCE.md` names the commit that produced the files.

To print one model:

```bash
javac -cp org.alloytools.alloy.dist/target/org.alloytools.alloy.dist.jar -d cpp-port-reference/build/classes cpp-port-reference/src/ParseTreePrinter.java
java -cp org.alloytools.alloy.dist/target/org.alloytools.alloy.dist.jar:cpp-port-reference/build/classes ParseTreePrinter model.als
```
