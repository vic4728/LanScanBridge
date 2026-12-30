using LanScanBridge.Core;

namespace LanScanBridge.Tests;

public class PairingServiceTests
{
    [Fact]
    public void Code_is_six_digits_and_rotates_when_expired()
    {
        using var db = new TestDatabase();
        var time = new ManualTimeProvider();
        var pairing = new PairingService(db.Repository, time);

        var first = pairing.GetSnapshot();
        Assert.Matches("^[0-9]{6}$", first.Code);
        Assert.Equal(300, first.RemainingSeconds);

        time.Advance(TimeSpan.FromSeconds(299));
        Assert.Equal(first.Code, pairing.GetSnapshot().Code);
        Assert.Equal(1, pairing.GetSnapshot().RemainingSeconds);

        time.Advance(TimeSpan.FromSeconds(1));
        var rotated = pairing.GetSnapshot();
        Assert.NotEqual(first.Code, rotated.Code);
        Assert.Equal(300, rotated.RemainingSeconds);
    }

    [Fact]
    public void Successful_pairing_issues_a_working_token_and_rotates_the_code()
    {
        using var db = new TestDatabase();
        var time = new ManualTimeProvider();
        var pairing = new PairingService(db.Repository, time);
        var code = pairing.GetSnapshot().Code;

        var failed = pairing.TryPair("phone-1", "Pixel 10", "000000" == code ? "111111" : "000000");
        Assert.False(failed.Success);
        Assert.NotNull(failed.Error);

        var success = pairing.TryPair("phone-1", "Pixel 10", code);
        Assert.True(success.Success);
        Assert.False(string.IsNullOrWhiteSpace(success.Token));
        Assert.True(pairing.TryAuthenticate("phone-1", success.Token!));
        Assert.False(pairing.TryAuthenticate("phone-2", success.Token!));
        Assert.False(pairing.TryAuthenticate("phone-1", TokenHasher.NewToken()));

        var nextCode = pairing.GetSnapshot().Code;
        Assert.NotEqual(code, nextCode);
        Assert.False(pairing.TryPair("phone-2", "Other", code).Success);
    }

    [Fact]
    public void Global_lockout_slows_down_code_guessing()
    {
        using var db = new TestDatabase();
        var time = new ManualTimeProvider();
        var pairing = new PairingService(db.Repository, time);
        var code = pairing.GetSnapshot().Code;
        var wrong = code == "000000" ? "111111" : "000000";

        for (var i = 0; i < 7; i++)
        {
            var failure = pairing.TryPair("attacker", "Unknown", wrong);
            Assert.False(failure.Success);
            Assert.False(failure.LockedOut);
        }

        var locked = pairing.TryPair("attacker", "Unknown", wrong);
        Assert.True(locked.LockedOut);
        Assert.True(locked.RetryAfterMs > 0);

        // Even the real code is rejected while the lockout is active.
        Assert.False(pairing.TryPair("phone-1", "Pixel 10", code).Success);

        time.Advance(TimeSpan.FromMilliseconds(locked.RetryAfterMs + 1));
        var freshCode = pairing.GetSnapshot().Code;
        Assert.True(pairing.TryPair("phone-1", "Pixel 10", freshCode).Success);
    }
}
