# DBeaver MCP

An [MCP (Model Context Protocol)](https://modelcontextprotocol.io/) server that connects AI tools to your databases through [DBeaver](https://dbeaver.io/). It reads your existing DBeaver connection configurations and lets you run read-only SQL queries directly from AI assistants like Claude Code and Gemini CLI.

Built with Spring Boot and Spring AI. Communicates via STDIO.

## 项目简介

DBeaver MCP 读取本机 DBeaver 中已配置的数据库连接，让 Codex、Claude Code 和 Gemini CLI 等 AI 工具列出连接并执行只读 SQL 查询。服务通过标准输入输出（STDIO）通信。

支持 PostgreSQL、Oracle、Firebird、MySQL、SQLite、达梦和 GaussDB。运行需要 Java 25。使用 GaussDB 时，还需指定华为 JDBC 驱动 `gsjdbc4.jar` 的路径。macOS 上的 Codex 接入步骤见 [安装说明](#codex-on-macos)。

## Supported Databases

| Database   | Compatibility | Driver         |
|------------|---------------|----------------|
| PostgreSQL | Any version   | org.postgresql |
| Oracle     | 11+           | ojdbc11        |
| Firebird   | 2.5+          | Jaybird        |
| MySQL      | DBeaver provider `mysql` | MySQL Connector/J |
| SQLite     | DBeaver provider `sqlite`, existing database files | Xerial SQLite JDBC |
| Dameng     | DBeaver provider `dameng`, DM8 | Dameng JDBC |
| GaussDB    | DBeaver provider `gaussdb`, `gaussdb-jdbc` driver with a `jdbc:postgresql:` URL | Huawei `gsjdbc4`, supplied locally |

## Limitations

- **SSH: password authentication only.** Connections that use SSH key-based authentication (public/private key) are not supported and will be automatically filtered out. Only SSH connections configured with password authentication in DBeaver will work.
- **Read-only queries only.** For MySQL, SQLite, Dameng and GaussDB, each input must parse as a single SELECT query. The server rejects SELECT INTO, locking clauses and executable comments. MySQL, Dameng and GaussDB use database-enforced read-only transactions. SQLite opens existing files in read-only mode. Use database accounts restricted to read privileges, especially on servers with stored routines or extensions.
- **DBeaver connections only.** The server discovers databases from DBeaver's configuration files. You cannot provide manual connection strings.

## Getting Started

### Prerequisites

- [DBeaver](https://dbeaver.io/) installed with at least one database connection configured.
- The Linux and Windows launchers download a JRE on first run. Running the JAR directly on macOS requires Java 25.

### 1. Download

To use the four added database providers, [build this checkout](#building-from-source). For the original database providers, the upstream [Releases](https://github.com/FelipeFlohr/dbeaver-mcp/releases) page provides archives for Linux and Windows.

- **Linux:** `dbeaver-mcp-linux.tar.gz`
- **Windows:** `dbeaver-mcp-windows.zip`

Extract the archive to a directory of your choice. It contains two files:

```
dbeaver-mcp.jar
run.sh (Linux) / run.bat (Windows)
```

### 2. Add the MCP Server to Your AI Tool

#### Codex on macOS

Register the JAR built from this checkout using the absolute paths to Java and the JAR.

```bash
codex mcp add dbeaver-mcp -- /path/to/java-25/bin/java \
  -jar /path/to/dbeaver-mcp.jar \
  --spring.main.web-application-type=none \
  --dbeavermcp.gaussdb.driver-jar=/path/to/gsjdbc4-1.1.jar
```

For GaussDB, point `dbeavermcp.gaussdb.driver-jar` to the Huawei JAR configured in DBeaver's Driver Manager. For other providers you can omit this argument. The server loads Huawei's driver separately so PostgreSQL can keep using its bundled driver.

Open a new Codex chat and use `list_available_connections` to discover connection names.

For Claude Code and Gemini CLI, the following examples use the upstream platform launchers. Substitute the Java command and locally built JAR to use the added providers.

---

#### Claude Code

##### Project scope (shared with your team via `.mcp.json`)

**Linux:**

```bash
claude mcp add --scope project --transport stdio dbeaver-mcp -- /path/to/dbeaver-mcp-linux/run.sh
```

**Windows:**

```bash
claude mcp add --scope project --transport stdio dbeaver-mcp -- cmd /c C:\path\to\dbeaver-mcp-windows\run.bat
```

##### User scope (available across all your projects)

**Linux:**

```bash
claude mcp add --scope user --transport stdio dbeaver-mcp -- /path/to/dbeaver-mcp-linux/run.sh
```

**Windows:**

```bash
claude mcp add --scope user --transport stdio dbeaver-mcp -- cmd /c C:\path\to\dbeaver-mcp-windows\run.bat
```

> Replace `/path/to/` or `C:\path\to\` with the actual path where you extracted the archive.

---

#### Gemini CLI

Add the server to your `~/.gemini/settings.json` file. Create the file if it does not exist.

**Linux:**

```json
{
  "mcpServers": {
    "dbeaver-mcp": {
      "command": "/path/to/dbeaver-mcp-linux/run.sh"
    }
  }
}
```

**Windows:**

```json
{
  "mcpServers": {
    "dbeaver-mcp": {
      "command": "cmd",
      "args": ["/c", "C:\\path\\to\\dbeaver-mcp-windows\\run.bat"]
    }
  }
}
```

> Replace the paths with the actual path where you extracted the archive.

---

### 3. Verify

Once configured, you can verify the connection by asking your AI tool to list the available database connections. For example:

```
List my available database connections.
```

## Available Tools

The server exposes two MCP tools:

| Tool                         | Description                                                                                                            |
|------------------------------|------------------------------------------------------------------------------------------------------------------------|
| `list_available_connections` | Lists supported database connections configured in DBeaver, including connection name, database type, URL, and SSH details.   |
| `execute_read_only_query`    | Executes one or more read-only SQL statements against a named connection. Results are returned as rows of column/value maps. |

## Configuration

By default, the server reads DBeaver's configuration files from the standard location for your operating system:

| OS      | Default path                                                              |
|---------|---------------------------------------------------------------------------|
| Linux   | `~/.local/share/DBeaverData/workspace6/General/.dbeaver/`                 |
| macOS   | `~/Library/DBeaverData/workspace6/General/.dbeaver/`          |
| Windows | `%APPDATA%\DBeaverData\workspace6\General\.dbeaver\`                      |

On macOS, the server also checks the legacy layout with a second `DBeaverData` directory when the primary configuration is missing. If your DBeaver configuration is in a different location, you can override the paths by passing arguments to the launcher script:

```bash
./run.sh --dbeavermcp.dbeaver.config.data-sources-file-path=/custom/path/data-sources.json \
         --dbeavermcp.dbeaver.config.credentials-config-file-path=/custom/path/credentials-config.json
```

To pass these arguments through an MCP configuration, add them to the command args. For example, in Claude Code:

```bash
claude mcp add --scope user --transport stdio dbeaver-mcp -- /path/to/run.sh \
  --dbeavermcp.dbeaver.config.data-sources-file-path=/custom/path/data-sources.json
```

Or in Gemini CLI (`~/.gemini/settings.json`):

```json
{
  "mcpServers": {
    "dbeaver-mcp": {
      "command": "/path/to/dbeaver-mcp-linux/run.sh",
      "args": [
        "--dbeavermcp.dbeaver.config.data-sources-file-path=/custom/path/data-sources.json"
      ]
    }
  }
}
```

## Building from Source

Requirements: Java 25.

```bash
cd dbeaver-mcp
./gradlew bootJar
```

The output jar will be at `dbeaver-mcp/build/libs/dbeaver-mcp.jar`.

The upstream Gradle configuration resolves the `dbeaver-config` modules from GitHub Packages. To build without GitHub Packages credentials, download the standalone JAR from the [upstream 0.4.0 release](https://github.com/FelipeFlohr/dbeaver-mcp/releases/tag/0.4.0), verify its published checksum, and extract the two modules. Run the following from the Gradle project directory, `dbeaver-mcp/`.

```bash
mkdir -p /path/to/upstream-config-jars
unzip -j /path/to/upstream/dbeaver-mcp.jar 'BOOT-INF/lib/dbeaver-config-*.jar' \
  -d /path/to/upstream-config-jars
./gradlew -PdbeaverConfigJarDir=/path/to/upstream-config-jars bootJar
```
