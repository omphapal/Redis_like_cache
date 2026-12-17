"""Package a verified working tree. Run from the repository root after a full build."""
from hashlib import sha256
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED

output=Path("release")
output.mkdir(exist_ok=True)
docs = [Path(f) for f in (
    "README.md PROGRESS.md CONFIGURATION.md SECURITY.md RECOVERY.md BENCHMARKS.md "
    "ARCHITECTURE.md COMPATIBILITY.md COMMANDS.md SDK.md CHANGELOG.md ROADMAP.md").split()]
for ext in ["md","txt","json","jsonl","png"]:
    docs.extend(Path("docs").rglob("*."+ext))
run = [Path("omcache.properties"),*Path("config").glob("*.properties")]
for app in ["benchmark","cli","stop","run","run-low-memory","run-dashboard"]:
    run.extend([Path(app+".cmd"),Path(app+".sh")])
jars=[Path("dist/omcache-"+n+".jar") for n in ("server","cli","client")]
runtime=run+docs+[Path("dist/SHA256SUMS"),*jars]
source=run+docs+[Path(f) for f in (
    "pom.xml build.sh build.cmd test.sh test.cmd mvnw mvnw.cmd "
    ".mvn/wrapper/maven-wrapper.properties .gitignore .dockerignore .gitattributes "
    "Dockerfile docker-compose.yml AGENTS.md CONTRIBUTING.md studio/package.json "
    "studio/package-lock.json studio/tsconfig.json studio/vite.config.js "
    "studio/eslint.config.js studio/index.html studio/public/THIRD-PARTY-NOTICES.txt "
    "tests/tools-pom.xml").split()]
for pattern in (".github/**/*.md",".github/workflows/*.yml","omcache-*/pom.xml",
                "omcache-*/src/**/*.java","omcache-*/src/**/*.imports",
                "studio/src/*.tsx","studio/src/*.ts","studio/src/*.css","studio/tests/*.py",
                "scripts/*.py","scripts/*.java","tests/*.py","tests/*.java",
                "tests/jmh/*.java","examples/*.java"):
    source.extend(Path(".").glob(pattern))
archives=[]
for variant,files in [("Runtime",runtime),("Source",source)]:
    name="OmCache-Studio-0.1.0-"+variant
    path=output/(name+".zip")
    with ZipFile(path,"w",compression=ZIP_DEFLATED,compresslevel=9) as z:
        for f in sorted(set(files)):
            if f.is_symlink() or not f.is_file() or not f.resolve().is_relative_to(Path.cwd()):
                raise ValueError(f)
            z.write(f,name+"/"+f.as_posix())
    with ZipFile(path) as z:
        assert z.testzip() is None
        print(path, len(z.namelist()),"files")
    archives.append(path)
standalone=output/"omcache-server.jar"
standalone.write_bytes(jars[0].read_bytes())
(output/"SHA256SUMS.txt").write_text("".join(
    sha256(p.read_bytes()).hexdigest()+"  "+p.name+"\n" for p in [*archives,standalone]))
