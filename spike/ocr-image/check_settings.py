"""Compare the settings of a real container with part 04, section 15.2. Prints them; exit 1 if one is different."""
import json
import subprocess
import sys

MIB = 1024 * 1024
data = json.loads(subprocess.check_output(["docker", "inspect", sys.argv[1]]))[0]
host = data["HostConfig"]
tmpfs = {path: set(options.split(",")) for path, options in (host["Tmpfs"] or {}).items()}
walls = {"nosuid", "nodev", "noexec"}
have = {
    "user": data["Config"]["User"],
    "read-only root": host["ReadonlyRootfs"],
    "memory": host["Memory"],
    "memory + swap": host["MemorySwap"],
    "memory folders": sorted(tmpfs),
    "/work": walls | {"size=1536m"} <= tmpfs.get("/work", set()),
    "/tmp": walls | {"size=256m"} <= tmpfs.get("/tmp", set()),
    "cpu": host["NanoCpus"],
    "processes": host["PidsLimit"],
    "capabilities dropped": host["CapDrop"],
    "capabilities added": host["CapAdd"] or [],
    "security options": host["SecurityOpt"],
    "privileged": host["Privileged"],
    "core dump": [[u["Name"], u["Soft"], u["Hard"]] for u in host["Ulimits"] or []],
    "restart": host["RestartPolicy"]["Name"],
    "ipc": host["IpcMode"],
    "log": host["LogConfig"]["Type"],
    "network": host["NetworkMode"],
    "mounts": [[m["Type"], m["Destination"], m["RW"]] for m in data["Mounts"]],
    "runtime": host["Runtime"],
}
want = {
    "user": "10001:10001", "read-only root": True, "memory": 4096 * MIB, "memory + swap": 4096 * MIB,
    "memory folders": ["/tmp", "/work"], "/work": True, "/tmp": True, "cpu": 4_000_000_000, "processes": 512,
    "capabilities dropped": ["ALL"], "capabilities added": [], "security options": ["no-new-privileges"],
    "privileged": False, "core dump": [["core", 0, 0]], "restart": "no", "ipc": "private", "log": "none",
    "network": "none", "mounts": [["volume", "/signatures", False]], "runtime": "runc",
}
wrong = [key for key in want if have[key] != want[key]]
print("settings read back:", json.dumps(have))
print("wrong:", wrong or "none")
sys.exit(1 if wrong else 0)
