import sys, threading, time

out_lock = threading.Lock()
search_no = 0

def out(s):
    with out_lock:
        sys.stdout.write(s + "\n")
        sys.stdout.flush()

def think(n):
    # First search answers slowly with a move that must never be reported; later ones answer fast.
    if n == 1:
        time.sleep(1.2)
        out("info depth 12 score cp 20 pv a2a3")
        out("bestmove a2a3")
    else:
        time.sleep(0.15)
        out("info depth 12 score cp 30 pv e2e4")
        out("bestmove e2e4")

for line in sys.stdin:
    line = line.strip()
    if line == "uci":
        out("id name FakeEngine")
        out("uciok")
    elif line == "isready":
        out("readyok")
    elif line.startswith("position"):
        pass
    elif line.startswith("go"):
        search_no += 1
        threading.Thread(target=think, args=(search_no,), daemon=True).start()
    elif line == "stop":
        pass
    elif line == "quit":
        break
