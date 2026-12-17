"""Run against child processes only. See docs/research.md for pins and setup."""
import argparse
import contextlib
from pathlib import Path
import random
import socket
import subprocess
import tempfile
import time
import uuid

import redis


@contextlib.contextmanager
def isolated(command, reference=False):
    with tempfile.TemporaryDirectory() as directory:
        with socket.socket() as probe:
            probe.bind(('127.0.0.1', 0))
            port = probe.getsockname()[1]
        argv = command + ['--port', str(port)]
        if reference:
            argv += ['--bind', '127.0.0.1', '--save', '', '--appendonly', 'no']
        child = subprocess.Popen(argv, cwd=directory, stdout=subprocess.DEVNULL)
        try:
            for _ in range(150):
                if child.poll() is not None:
                    raise RuntimeError('Server exited during startup')
                try:
                    with socket.create_connection(('127.0.0.1', port), timeout=1):
                        time.sleep(0.1)
                except ConnectionRefusedError:
                    time.sleep(.05)
                    continue
                if child.poll() is not None:
                    raise RuntimeError('Port occupied')
                yield port
                return
            raise TimeoutError('Server failed to start')
        finally:
            child.terminate()
            try:
                child.wait(5)
            except subprocess.TimeoutExpired:
                child.kill()
                child.wait()


def run(port, prefix, cli=None):
    c = redis.Connection(host='127.0.0.1', port=port, protocol=2, socket_timeout=3)
    def call(*args):
        c.send_command(*args)
        try:
            return c.read_response()
        except redis.ResponseError as ex:
            return ('error', str(ex).split(' ')[0] == 'WRONGTYPE')
    output = []
    def check(*args):
        output.append((args[0], call(*args)))
    try:
        if cli:
            value = subprocess.check_output([cli, '-h', '127.0.0.1', '-p', str(port),
                                             '--raw', 'PING'], timeout=3)
            assert value.strip() == b'PONG'
        key = prefix + b':a'
        other = prefix + b':b\x00\r\n\xff'
        check('PING')
        check('ECHO', b'\x00\xff\r\n')
        check('DEL', key)
        check('PTTL', key)
        check('SET', key, 'one', 'XX')
        check('SET', key, 'one', 'NX')
        check('SET', key, 'two', 'NX')
        check('SET', key, 'two', 'NX', 'XX')
        check('SET', key, 'two', 'PX', 0)
        check('GET', key)
        check('TYPE', key)
        check('SET', other, b'\r\n\x00\xff')
        check('GET', other)
        check('EXISTS', other, other, key)
        check('PTTL', other)
        check('SET', key, 2**63-1)
        check('INCR', key)
        check('GET', key)
        check('SET', key, -(2**63))
        check('DECR', key)
        check('GET', key)
        check('SET', key, '42', 'PX', 30000)
        check('SET', key, '24', 'XX', 'KEEPTTL')
        output.append(('ttl retained', 0 < call('PTTL', key) <= 30000))
        check('PERSIST', key)
        check('PTTL', key)
        check('SET', key, 'v', 'PX', 80)
        check('SET', key, 'kept')
        check('SET', other, 'gone', 'PX', 100)
        deadline = time.monotonic()+2
        while call('GET', other) is not None and time.monotonic() < deadline:
            time.sleep(.02)
        check('GET', other)
        check('PTTL', other)
        check('GET', key)
        check('PTTL', key)
        for op, *argv in [
                ('LPUSH', 'x','y'), ('RPUSH','z'), ('TYPE',), ('GET',),
                ('LRANGE',0,-1), ('LINDEX',-1), ('LLEN',), ('LPOP',), ('RPOP',), ('DEL',),
                ('HSET','f','v','g','3'), ('HGET','f'), ('HMGET','g','missing'), ('HINCRBY','g',-1),
                ('HEXISTS','f'), ('HDEL','g'), ('HLEN',), ('DEL',),
                ('SADD','a','b','a'), ('SCARD',), ('SISMEMBER','a'), ('SREM','a','b'), ('TYPE',),
                ('ZADD','2','c','1','b','1','a'), ('ZRANGE',0,-1,'WITHSCORES'), ('ZRANK','b'),
                ('ZINCRBY',2,'a'), ('ZCARD',), ('ZCOUNT',1,2), ('ZREM','c'), ('DEL',),
                ('SETBIT',9,1), ('GETBIT',9), ('BITCOUNT',), ('GET',), ('DEL',)]:
            check(op, other, *argv)
        seed = random.Random(74123)
        for _ in range(500):
            k = prefix + b':' + bytes([seed.randrange(20)+65])
            op = seed.choice(['GET','DEL','SET','INCR','DECR','EXISTS','TYPE','STRLEN'])
            if op == 'SET':
                check(op, k, seed.randint(-200, 200), seed.choice(['NX','XX']))
            else:
                check(op, k)
        c.send_packed_command(c.pack_commands([('SET',other,'5'), ('INCR',other), ('GET',other)]))
        output.append(('pipeline', [c.read_response() for _ in range(3)]))
        cursor, seen = 0, set()
        for _ in range(500):
            cursor, batch = call('SCAN',cursor,'MATCH',prefix+b':*','COUNT',3)
            seen.update(batch)
            if int(cursor)==0:
                break
        else:
            raise AssertionError('SCAN did not terminate')
        output.append(('scan', sorted(seen)))
        c.disconnect()
        check('GET', other)
        return output
    finally:
        c.disconnect()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--redis', type=Path, required=True)
    parser.add_argument('--valkey', type=Path, required=True)
    parser.add_argument('--cli', type=Path)
    parser.add_argument('--jar', type=Path, default=Path('dist/omcache-server.jar'))
    args = parser.parse_args()
    failures = 0
    for binary in (args.redis, args.valkey):
        path = str(binary.resolve())
        prefix = b'diff:' + uuid.uuid4().hex.encode()
        print(subprocess.check_output([path,'--version'], text=True).strip())
        with isolated([path], True) as port:
            expected = run(port, prefix, args.cli)
        with isolated(['java','-Xmx256m','-jar',str(args.jar.resolve())]) as port:
            actual = run(port, prefix, args.cli)
        mismatches = [(i,x,y) for i,(x,y) in enumerate(zip(expected,actual,strict=True)) if x!=y]
        failures += len(mismatches)
        print(f'{len(expected)} checks, {len(mismatches)} mismatches', mismatches[:10])
    raise SystemExit(1 if failures else 0)


if __name__ == '__main__':
    main()
