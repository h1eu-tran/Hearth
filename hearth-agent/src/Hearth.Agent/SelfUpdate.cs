using System.Diagnostics;
using Hearth.Agent.Core;

namespace Hearth.Agent;

/** The Windows side of an update: the downloaded exe replaces the installed one once that has quit. See [ExeSwap]. */
internal static class SelfUpdate
{
    private static string WorkDir => Path.Combine(Path.GetDirectoryName(Program.LogPath)!, "update");
    private static readonly TimeSpan ComeUp = TimeSpan.FromSeconds(45);

    /** Only the one-file exe can be replaced. A build started from Visual Studio or `dotnet run` is left alone. */
    private static bool OneFile =>
#pragma warning disable IL3000 // Empty in a one-file program, which is exactly the question.
        typeof(SelfUpdate).Assembly.Location.Length == 0;
#pragma warning restore IL3000

    public static Updater Create(Func<Task> quit)
    {
        var http = new HttpClient { Timeout = Timeout.InfiniteTimeSpan };
        http.DefaultRequestHeaders.UserAgent.ParseAdd("HearthAgent");
        return new Updater(http, AgentServer.Version, WorkDir, OneFile ? exe => HandOver(exe, quit) : null, Program.Log);
    }

    /** Starts the downloaded exe as the installer, and quits only once it says it is running. */
    private static async Task HandOver(string newExe, Func<Task> quit)
    {
        var target = Environment.ProcessPath!;
        // Fails here, while the old one still runs, when the folder can't be written to.
        var probe = target + ".probe";
        try { await File.WriteAllTextAsync(probe, ""); File.Delete(probe); }
        catch (UnauthorizedAccessException) { throw new InvalidDataException("Không ghi được vào thư mục chứa HearthAgent.exe. Chuyển file sang thư mục khác, ví dụ C:\\Hearth"); }

        var name = $@"Local\HearthUpdate-{Guid.NewGuid():N}";
        using var ready = new EventWaitHandle(false, EventResetMode.ManualReset, name);
        Start(newExe, "--install", target, Environment.ProcessId.ToString(), name).Dispose();
        if (!await Task.Run(() => ready.WaitOne(ComeUp))) throw new InvalidDataException("Bản mới không chạy được trên PC này");
        await quit();
    }

    private static Process Start(string exe, params string[] args)
    {
        var psi = new ProcessStartInfo(exe) { UseShellExecute = false, WorkingDirectory = Path.GetDirectoryName(exe)! };
        foreach (var a in args) psi.ArgumentList.Add(a);
        return Process.Start(psi)!;
    }

    public static void Signal(string name)
    {
        if (EventWaitHandle.TryOpenExisting(name, out var e)) using (e) e.Set();
    }

    /** Runs in the downloaded exe: `--install <target> <old pid> <event>`. */
    public static void Install(string target, int oldPid, string started)
    {
        Process? old = null;
        try { old = Process.GetProcessById(oldPid); } catch (ArgumentException) { }
        Signal(started);
        using (old)
        {
            if (old != null && !old.WaitForExit(30_000)) { old.Kill(); old.WaitForExit(5_000); }
        }
        var updated = ExeSwap.Run(target, Environment.ProcessPath!, exe =>
        {
            var name = $@"Local\HearthUpdate-{Guid.NewGuid():N}";
            using var up = new EventWaitHandle(false, EventResetMode.ManualReset, name);
            using var p = Start(exe, "--background", "--updated", name);
            using var ended = new ManualResetEvent(false) { SafeWaitHandle = new(p.Handle, false) };
            if (WaitHandle.WaitAny([up, ended], ComeUp) == 0) return true;
            if (!p.HasExited) { p.Kill(true); p.WaitForExit(5_000); }
            return false;
        }, Program.Log);
        if (!updated) Start(target, "--background", "--update-failed").Dispose();
    }

    /** What an update leaves behind. The installer may still be closing, so it is tried for a moment. */
    public static void CleanUp() => Task.Run(() =>
    {
        try
        {
            if (OneFile && File.Exists(Environment.ProcessPath + ".old")) ExeSwap.Retry(() => File.Delete(Environment.ProcessPath + ".old"));
            if (Directory.Exists(WorkDir)) ExeSwap.Retry(() => Directory.Delete(WorkDir, true));
        }
        catch (Exception e) { Program.Log($"Old update files are still there: {e.Message}"); }
    });
}
