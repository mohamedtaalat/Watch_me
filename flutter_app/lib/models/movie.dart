/// Returns null for empty values and for OMDb's "N/A" placeholder.
String? cleanField(dynamic value) {
  if (value is! String) return null;
  final text = value.trim();
  if (text.isEmpty || text.toLowerCase() == 'n/a') return null;
  return text;
}

/// One row of the search results list (OMDb `?s=`).
class MovieSummary {
  final String imdbId;
  final String title;
  final String? year;
  final String? type;
  final String? poster;

  const MovieSummary({
    required this.imdbId,
    required this.title,
    this.year,
    this.type,
    this.poster,
  });

  factory MovieSummary.fromJson(Map<String, dynamic> json) => MovieSummary(
        imdbId: (json['imdbID'] ?? '') as String,
        title: cleanField(json['Title']) ?? 'Unknown title',
        year: cleanField(json['Year']),
        type: cleanField(json['Type']),
        poster: cleanField(json['Poster']),
      );
}

/// Full movie info for the details page (OMDb `?i=`).
class MovieDetails {
  final String imdbId;
  final String? title;
  final String? year;
  final String? type;
  final String? rated;
  final String? runtime;
  final String? genre;
  final String? plot;
  final String? poster;
  final String? imdbRating;
  final String? imdbVotes;
  final String? director;
  final String? writer;
  final String? actors;
  final String? released;
  final String? language;
  final String? country;
  final String? awards;
  final String? totalSeasons;
  final String? metascore;
  final List<MapEntry<String, String>> ratings;

  const MovieDetails({
    required this.imdbId,
    this.title,
    this.year,
    this.type,
    this.rated,
    this.runtime,
    this.genre,
    this.plot,
    this.poster,
    this.imdbRating,
    this.imdbVotes,
    this.director,
    this.writer,
    this.actors,
    this.released,
    this.language,
    this.country,
    this.awards,
    this.totalSeasons,
    this.metascore,
    this.ratings = const [],
  });

  factory MovieDetails.fromJson(Map<String, dynamic> json) {
    final ratings = <MapEntry<String, String>>[];
    final rawRatings = json['Ratings'];
    if (rawRatings is List) {
      for (final r in rawRatings) {
        if (r is Map) {
          final source = cleanField(r['Source']);
          final value = cleanField(r['Value']);
          if (source != null && value != null) {
            ratings.add(MapEntry(source, value));
          }
        }
      }
    }

    return MovieDetails(
      imdbId: (json['imdbID'] ?? '') as String,
      title: cleanField(json['Title']),
      year: cleanField(json['Year']),
      type: cleanField(json['Type']),
      rated: cleanField(json['Rated']),
      runtime: cleanField(json['Runtime']),
      genre: cleanField(json['Genre']),
      plot: cleanField(json['Plot']),
      poster: cleanField(json['Poster']),
      imdbRating: cleanField(json['imdbRating']),
      imdbVotes: cleanField(json['imdbVotes']),
      director: cleanField(json['Director']),
      writer: cleanField(json['Writer']),
      actors: cleanField(json['Actors']),
      released: cleanField(json['Released']),
      language: cleanField(json['Language']),
      country: cleanField(json['Country']),
      awards: cleanField(json['Awards']),
      totalSeasons: cleanField(json['totalSeasons']),
      metascore: cleanField(json['Metascore']),
      ratings: ratings,
    );
  }
}
