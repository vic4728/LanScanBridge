import sys, paramiko

HOST, USER, PWD = "119.23.59.42", "root", "Lzwei@4728"
ROOT = "/www/wwwroot/qr.viclai.top"


def connect():
    c = paramiko.SSHClient()
    c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    c.connect(HOST, 22, USER, PWD, timeout=20)
    return c


def run(c, cmd):
    _, out, err = c.exec_command(cmd)
    return out.read().decode("utf-8", "replace").strip(), err.read().decode("utf-8", "replace").strip()


def main():
    action = sys.argv[1]
    c = connect()
    sftp = c.open_sftp()
    try:
        if action == "put":
            local, remote = sys.argv[2], sys.argv[3]
            tmp = "/root/_upload.tmp"
            sftp.put(local, tmp)
            out, err = run(c, "mv -f %s '%s' && chown www:www '%s' && chmod 644 '%s' && stat -c '%%s' '%s'" % (tmp, remote, remote, remote, remote))
            print("uploaded", out, err)
        elif action == "putraw":
            local, remote = sys.argv[2], sys.argv[3]
            tmp = "/root/_upload.tmp"
            sftp.put(local, tmp)
            out, err = run(c, "mv -f %s '%s' && chmod 644 '%s' && stat -c '%%s' '%s'" % (tmp, remote, remote, remote))
            print("written", out, err)
        elif action == "cat":
            remote = sys.argv[2]
            with sftp.open(remote) as f:
                sys.stdout.reconfigure(encoding="utf-8")
                sys.stdout.write(f.read().decode("utf-8"))
        elif action == "ls":
            out, err = run(c, sys.argv[2])
            print(out, err)
    finally:
        sftp.close()
        c.close()


if __name__ == "__main__":
    main()
